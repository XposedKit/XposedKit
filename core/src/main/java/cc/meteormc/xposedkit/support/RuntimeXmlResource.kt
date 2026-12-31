package cc.meteormc.xposedkit.support

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.content.res.StringBlock
import android.content.res.XmlBlock
import android.content.res.XmlResourceParser
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import androidx.annotation.CallSuper
import cc.meteormc.xposedkit.allocate
import cc.meteormc.xposedkit.call
import cc.meteormc.xposedkit.get
import cc.meteormc.xposedkit.nativelib.NativeBridge
import cc.meteormc.xposedkit.new
import cc.meteormc.xposedkit.put
import cc.meteormc.xposedkit.reflect
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 用于在运行时动态创建 [XmlResourceParser]
 *
 * 这是一种资源钩子的替代性方案（实验性功能 谨慎使用），
 * 其原理是通过构建 XML 元素树，并将其编译为 Android Binary XML，
 * 最终构造可供资源系统 API 消费的类型
 *
 * 使用示例：
 *
 * ```kotlin
 * RuntimeXmlResource.create {
 *     // fromXMLParser(parser)
 *     // fromDom(context, node)
 *     // fromFile(context, file)
 *
 *     name = "LinearLayout"
 *     attribute {
 *         namespace = RuntimeXmlResource.ANDROID_NS
 *         name = "layout_width"
 *         value = "match_parent"
 *         resolve(context)
 *     }
 *     attribute {
 *         namespace = RuntimeXmlResource.ANDROID_NS
 *         name = "layout_height"
 *         value = "wrap_content"
 *         resolve(context)
 *     }
 *     child {
 *         name = "include"
 *         attribute {
 *             namespace = RuntimeXmlResource.ANDROID_NS
 *             name = "layout"
 *             value = "@layout/item"
 *             valueData = 0x7f020001
 *             valueType = TypedValue.TYPE_REFERENCE
 *         }
 *     }
 * }
 * ```
 */
@OptIn(ExperimentalUnsignedTypes::class)
object RuntimeXmlResource {
    const val RESOURCE_NS_PREFIX = "http://schemas.android.com/apk/res"
    const val ANDROID_NS = "${RESOURCE_NS_PREFIX}/android"
    const val RES_AUTO_NS = "${RESOURCE_NS_PREFIX}-auto"

    private val isSdk372 = Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
    private val unitMapping = listOf(
        "px" to TypedValue.COMPLEX_UNIT_PX,
        "dp" to TypedValue.COMPLEX_UNIT_DIP,
        "dip" to TypedValue.COMPLEX_UNIT_DIP,
        "sp" to TypedValue.COMPLEX_UNIT_SP,
        "pt" to TypedValue.COMPLEX_UNIT_PT,
        "in" to TypedValue.COMPLEX_UNIT_IN,
        "mm" to TypedValue.COMPLEX_UNIT_MM
    ).sortedByDescending { it.first.length }.toMap(HashMap())

    private val attrsMethod: Method
    private val bagValueMethod: Method

    private val nativeStateClass: Class<*>?
    private val xmlBlockClass: Class<*>
    private val attributeDataMethod: Method
    private val attributeTypeMethod: Method
    private val stringBlockMethod: Method
    private val nativeStateField: Field?
    private val openCountField: Field?
    private val parseStateField: Field
    private val stringsField: Field

    init {
        AssetManager::class.reflect {
            attrsMethod = method("getStyleAttributes")!!
            bagValueMethod = method("getResourceBagText")!!
        }
        XmlBlock::class.reflect {
            xmlBlockClass = type
            attributeDataMethod = method("nativeGetAttributeData")!!
            attributeTypeMethod = method("nativeGetAttributeDataType")!!
            stringBlockMethod = method("nativeGetStringBlock")!!
            stringsField = field("mStrings")!!

            if (isSdk372) {
                nativeStateField = field("mState")
                openCountField = null
                nestedClass("NativeState")!!.reflect {
                    nativeStateClass = type
                }
            } else {
                nativeStateField = null
                nativeStateClass = null
                openCountField = field("mOpenCount")!!
            }

            XmlBlock.Parser::class.reflect {
                parseStateField = field("mParseState")!!
            }
        }
    }

    /**
     * 用于描述 XML 元素中的一个属性，及其解析后的 Android 资源属性信息
     *
     * 通过 [resolve] 函数来补全缺失的资源信息
     *
     * @property namespace 属性命名空间 URI
     * @property name 属性名称
     * @property value 属性的原始文本
     * @property attributeId 属性对应的资源 ID
     * @property valueData 属性解析后的 [TypedValue] 数据部分
     * @property valueType 属性解析后的 [TypedValue] 类型
     *
     * @see TypedValue
     */
    @ConsistentCopyVisibility
    data class XmlAttribute @PublishedApi internal constructor(
        var namespace: String? = null,
        var name: String? = null,
        var value: String? = null,
        var attributeId: Int = 0/*Resources.ID_NULL*/,
        var valueData: Int? = null,
        var valueType: Int? = null
    ) {
        /**
         * 解析并补全当前属性所需的资源信息
         *
         * 注意事项：
         * - 不支持解析 `@+id` 语法
         * - 已经存在的资源信息不会被覆盖
         *
         * @param context 用于解析的 [Context]
         * @throws IllegalStateException 当属性名称或属性值尚未设置时抛出
         */
        fun resolve(context: Context) {
            if (name == null || value == null) {
                throw IllegalStateException("Name and value must be set before resolving!")
            }

            if (attributeId == 0) {
                val ns = namespace
                val packageName = if (ns != null && ns.startsWith("$RESOURCE_NS_PREFIX/")) {
                    ns.removePrefix("$RESOURCE_NS_PREFIX/")
                } else {
                    context.packageName
                }

                attributeId = context.resolveIdentifier(name!!, "attr", packageName)
            }

            if (valueData == null || valueType == null) {
                val parsedValue = parseValue(context, attributeId)
                valueData = parsedValue.data
                valueType = parsedValue.type
            }
        }

        fun check() {
            require(name != null) { "Attribute name must not be null" }
            require(value != null) { "Attribute value must not be null" }
            require(attributeId != 0) { "Attribute ID must not be 0" }
            require(valueData != null) { "Value data must not be null" }
            require(valueType != null) { "Value type must not be null" }
        }
    }

    /**
     * 用于描述 XML 文档中的一个元素
     *
     * 支持通过 `DSL` 构建元素树，也支持从现有数据源导入元素结构。
     * 每个元素可以包含任意数量的属性和子元素
     *
     * @property name 元素名称
     * @property attributes 元素包含的属性列表
     * @property children 元素包含的子元素列表
     */
    @ConsistentCopyVisibility
    data class XmlElement @PublishedApi internal constructor(
        var name: String? = null,
        val attributes: MutableList<XmlAttribute> = mutableListOf(),
        val children: MutableList<XmlElement> = mutableListOf()
    ) {
        /**
         * 创建并添加一个 XML 属性
         *
         * @param block 用于配置属性的代码块
         * @throws IllegalArgumentException 当缺少必要信息时抛出
         */
        inline fun attribute(block: XmlAttribute.() -> Unit) {
            val attr = XmlAttribute().apply(block)
            attr.check()
            attributes.add(attr)
        }

        /**
         * 创建并添加一个子 XML 元素
         *
         * @param block 用于配置子元素的代码块
         * @throws IllegalArgumentException 当缺少必要信息时抛出
         */
        inline fun child(block: XmlElement.() -> Unit) {
            val child = XmlElement().apply(block)
            child.check()
            children.add(child)
        }

        /**
         * 从 [XmlResourceParser] 中读取 XML 结构并填充当前元素
         *
         * @param parser 数据来源
         */
        fun fromXMLParser(parser: XmlResourceParser) {
            if (parser !is XmlBlock) return

            // 以此来找到START_TAG
            parser.asAttributeSet()

            fun parse(element: XmlElement) {
                if (parser.eventType != XmlResourceParser.START_TAG) {
                    return
                }

                element.name = parser.name
                for (index in 0 until parser.attributeCount) {
                    val namespace = parser.getAttributeNamespace(index)
                    val name = parser.getAttributeName(index)
                    val value = parser.getAttributeValue(index)
                    val attributeId = parser.getAttributeNameResource(index)
                    element.attribute {
                        this.namespace = namespace
                        this.name = name
                        this.value = value
                        this.attributeId = attributeId

                        val parseState = parseStateField.get<Long>(parser)
                        valueData = attributeDataMethod.call(null, parseState, index)
                        valueType = attributeTypeMethod.call(null, parseState, index)
                    }
                }

                while (true) {
                    when (parser.next()) {
                        XmlResourceParser.START_TAG -> {
                            element.child { parse(this) }
                        }
                        XmlResourceParser.END_TAG -> {
                            if (parser.name == element.name) {
                                break
                            }
                        }
                        XmlResourceParser.END_DOCUMENT -> {
                            throw IllegalStateException("Unexpected end of document")
                        }
                    }
                }
            }

            parse(this)
        }

        /**
         * 从 DOM 节点中读取 XML 结构并填充当前元素
         *
         * @param context 用于解析资源信息的 [Context]
         * @param node 数据来源
         */
        fun fromDom(context: Context, node: Node) {
            name = node.localName

            val attrs = node.attributes
            for (i in 0 until attrs.length) {
                val attr = attrs.item(i)
                attribute {
                    namespace = attr.namespaceURI
                    name = attr.localName
                    value = attr.nodeValue
                    resolve(context)
                }
            }

            val childNodes = node.childNodes
            for (i in 0 until childNodes.length) {
                val child = childNodes.item(i)
                child { fromDom(context, child) }
            }
        }

        /**
         * 从文件中读取并解析 XML 文档，并使用文档根元素填充当前元素
         *
         * @param context 用于解析资源信息的 [Context]
         * @param file 数据来源
         */
        fun fromFile(context: Context, file: File) {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isXIncludeAware = false
            factory.isExpandEntityReferences = false

            val builder = factory.newDocumentBuilder()
            val document = builder.parse(file)
            fromDom(context, document.documentElement)
        }

        fun check() {
            require(name != null) { "Element name must not be null" }
        }
    }

    /**
     * 根据 `DSL` 定义编译并创建 [XmlResourceParser]
     *
     * 生成的实例可用于 Android 中的资源 API，
     * 使用完毕后应当及时调用 [XmlResourceParser.close] 来释放资源
     *
     * @param element 用于构造 XML 定义的代码块
     * @return 生成的 [XmlResourceParser] 实例
     */
    fun create(element: XmlElement.() -> Unit): XmlResourceParser {
        if (!NativeBridge.isAvailable) {
            throw IllegalStateException("NativeBridge is not available!")
        }

        val xml = XmlElement().apply(element)
        xml.check()

        val axml = compileAXML(xml)
        val parseState = NativeBridge.CreateXmlParseState(axml)
        val xmlBlock = xmlBlockClass.allocate().apply {
            val stringBlock = StringBlock(stringBlockMethod.call(null, parseState), false)
            stringsField.put(this, stringBlock)

            if (isSdk372) {
                nativeStateField!!.put(this, nativeStateClass!!.allocate())
            } else {
                // 当 openCount 归零后会触发 XmlBlock.close() 的内部逻辑
                // 并且因为 XmlBlock 是一个未初始化的不稳定对象 导致这个操作必定会引发崩溃
                // 由于每次创建 XmlBlock.Parser 时都会累加 mOpenCount 字段
                // 为了防止这种情况 我们可以为这个字段设置一个很小的值来避免
                openCountField!!.put(this, Int.MIN_VALUE)
            }
        }
        return XmlBlock.Parser::class.reflect {
            constructor(
                xmlBlockClass,
                Long::class.java,
                xmlBlockClass
            )!!.new<XmlBlock.Parser>(
                xmlBlock,
                parseState,
                xmlBlock
            )
        }
    }

    fun XmlResourceParser.asAttributeSet(): AttributeSet {
        do {
            if (eventType != XmlResourceParser.START_TAG) continue
            return this
        } while (next() != XmlResourceParser.END_DOCUMENT)
        throw IllegalStateException("No start tag found in the XML parser")
    }

    @SuppressLint("DiscouragedApi")
    private fun Context.resolveIdentifier(name: String, type: String?, pkg: String?): Int {
        val id = this.resources.getIdentifier(name, type, pkg)
        if (id == 0) {
            val message = buildString {
                append("Cannot resolve attribute $name")
                if (type != null) append(" of type $type")
                if (pkg != null) append(" in package $pkg")
            }
            throw IllegalArgumentException(message)
        }

        return id
    }

    private data class ParsedValue(val data: Int, val type: Int)

    private infix fun Int.parseTo(type: Int): ParsedValue {
        return ParsedValue(this, type)
    }

    private fun encodeComplex(value: Float, unit: Int): Int {
        require(value.isFinite()) {
            "Complex value must be finite: $value"
        }
        require(unit in 0..TypedValue.COMPLEX_UNIT_MASK) {
            "Invalid complex unit: $unit"
        }

        val limit = 1 shl 23
        if (value < -limit - 0.5f || value >= limit - 0.5f) {
            throw IllegalArgumentException("Complex value is out of range: $value")
        }

        fun pack(mantissa: Int, radix: Int): Int {
            require(mantissa < limit && mantissa >= -limit) {
                "Mantissa is out of range: $mantissa"
            }
            require(radix in 0..TypedValue.COMPLEX_RADIX_MASK) {
                "Invalid complex radix: $radix"
            }
            return ((mantissa and TypedValue.COMPLEX_MANTISSA_MASK) shl TypedValue.COMPLEX_MANTISSA_SHIFT) or
                    (radix shl TypedValue.COMPLEX_RADIX_SHIFT) or
                    unit
        }

        // If there's no fraction, use integer representation, as that's clearer
        if (value == value.toInt().toFloat()) {
            return pack(value.toInt(), TypedValue.COMPLEX_RADIX_23p0)
        }

        val magnitude = abs(value)
        // If the magnitude is 0, we don't need any magnitude digits
        if (magnitude < 1f) {
            return pack((value * (1 shl 23)).roundToInt(), TypedValue.COMPLEX_RADIX_0p23)
        }

        // If the magnitude is less than 2^8, use 8 magnitude digits
        if (magnitude < 1 shl 8) {
            return pack((value * (1 shl 15)).roundToInt(), TypedValue.COMPLEX_RADIX_8p15)
        }

        // If the magnitude is less than 2^16, use 16 magnitude digits
        if (magnitude < 1 shl 16) {
            return pack((value * (1 shl 7)).roundToInt(), TypedValue.COMPLEX_RADIX_16p7)
        }

        // The magnitude requires all 23 digits
        return pack(value.roundToInt(), TypedValue.COMPLEX_RADIX_23p0)
    }

    private fun XmlAttribute.parseValue(context: Context, attributeId: Int): ParsedValue {
        val value = value!!.trim()
        parseReference(context, value)?.let { return it }
        parseEnum(context, attributeId, value)?.let { return it }
        parseBoolean(value)?.let { return it }
        parseColor(value)?.let { return it }
        parseDimension(value)?.let { return it }
        parseFraction(value)?.let { return it }
        parseInt(value)?.let { return it }
        parseFloat(value)?.let { return it }
        parseHex(value)?.let { return it }
        return 0 parseTo TypedValue.TYPE_STRING
    }

    private fun parseReference(context: Context, value: String): ParsedValue? {
        if (value.length <= 1) return null
        val isAttr = if (value.startsWith("@")) {
            if (value.startsWith("@+")) {
                throw IllegalArgumentException("Resource creation is not supported at runtime: $value")
            }

            if (value == "@null") {
                return TypedValue.DATA_NULL_UNDEFINED parseTo TypedValue.TYPE_REFERENCE
            }

            if (value == "@empty") {
                return TypedValue.DATA_NULL_EMPTY parseTo TypedValue.TYPE_NULL
            }

            false
        } else if (value.startsWith("?")) {
            true
        } else {
            return null
        }

        val token = value.substring(1)
        val colon = token.indexOf(':')
        var resource = token
        var packageName: String? = null
        if (colon >= 0) {
            resource = token.substring(colon + 1)
            packageName = token.substring(0, colon)
        }

        val slash = resource.indexOf('/')
        val resType: String
        val dataType: Int
        if (isAttr) {
            resType = "attr"
            dataType = TypedValue.TYPE_ATTRIBUTE
        } else {
            if (slash !in 1..resource.lastIndex) return null
            resType = resource.substring(0, slash)
            dataType = TypedValue.TYPE_REFERENCE
        }

        val name = resource.substring(slash + 1)
        val id = context.resolveIdentifier(name, resType, packageName)
        return id parseTo dataType
    }

    private fun parseEnum(context: Context, attributeId: Int, value: String): ParsedValue? {
        val resources = context.resources
        val assets = resources.assets
        // 使用隐藏API来查找bag中的枚举项定义
        // 注意此方法本身是用于获取主题中的属性值
        // 但在这里也能够用来读取枚举列表
        val keys = attrsMethod.call<IntArray>(assets, attributeId)

        val attrs = mutableMapOf<String, Int>()
        for (key in keys) {
            val name = try {
                resources.getResourceEntryName(key)
            } catch (_: Exception) {
                continue
            }
            val value = bagValueMethod.call<CharSequence>(
                assets,
                attributeId,
                key
            ).toString().toIntOrNull() ?: continue
            attrs[name] = value
        }
        if (attrs.isEmpty()) {
            return null
        }

        val data = value.split('|').fold(0) { acc, part ->
            val enumValue = attrs[part.trim()] ?: return null
            acc or enumValue
        }
        return data parseTo TypedValue.TYPE_INT_DEC
    }

    private fun parseBoolean(value: String): ParsedValue? {
        val booleanValue = value.lowercase().toBooleanStrictOrNull() ?: return null
        val data = if (booleanValue) 1 else 0
        return data parseTo TypedValue.TYPE_INT_BOOLEAN
    }

    private fun parseColor(value: String): ParsedValue? {
        if (!value.startsWith('#')) return null
        val digits = value.substring(1)
            .map { it.digitToIntOrNull(16) ?: return null }
            .toIntArray()

        fun Int.expandHex() = (this shl 4) or this

        fun IntArray.toIntHex(): Int {
            var hex = 0L
            for (digit in this) {
                hex = (hex shl 4) or digit.toLong()
            }
            return hex.toInt()
        }

        val data = when (digits.size) {
            3 -> (0xFF shl 24) or
                    (digits[0].expandHex() shl 16) or
                    (digits[1].expandHex() shl 8) or
                    (digits[2].expandHex())

            4 -> (digits[0].expandHex() shl 24) or
                    (digits[1].expandHex() shl 16) or
                    (digits[2].expandHex() shl 8) or
                    (digits[3].expandHex())

            6 -> 0xFF000000.toInt() or digits.toIntHex()

            8 -> digits.toIntHex()

            else -> return null
        }
        return data parseTo TypedValue.TYPE_INT_COLOR_ARGB8
    }

    private fun parseDimension(value: String): ParsedValue? {
        val (suffix, unit) = unitMapping.entries
            .firstOrNull { value.endsWith(it.key) }
            ?: return null
        val number = value.dropLast(suffix.length)
            .trim()
            .toFloatOrNull()
            ?.takeIf { it.isFinite() }
            ?: return null
        val complex = encodeComplex(number, unit)
        return complex parseTo TypedValue.TYPE_DIMENSION
    }

    private fun parseFraction(value: String): ParsedValue? {
        val unit: Int
        val number = when {
            value.endsWith("%") -> {
                unit = TypedValue.COMPLEX_UNIT_FRACTION
                value.dropLast(1)
            }
            value.endsWith("%p") -> {
                unit = TypedValue.COMPLEX_UNIT_FRACTION_PARENT
                value.dropLast(2)
            }
            else -> return null
        }
        val percentage = number.trim()
            .toFloatOrNull()
            ?.takeIf { it.isFinite() }
            ?: return null

        // 应将百分数存储为比例数值
        // 因此50%将被编码为0.5 而不是50
        val ratio = percentage / 100f
        val complex = encodeComplex(ratio, unit)
        return complex parseTo TypedValue.TYPE_FRACTION
    }

    private fun parseInt(value: String): ParsedValue? {
        val intValue = value.toIntOrNull() ?: return null
        return intValue parseTo TypedValue.TYPE_INT_DEC
    }

    private fun parseFloat(value: String): ParsedValue? {
        val floatValue = value.toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        return floatValue.toRawBits() parseTo TypedValue.TYPE_FLOAT
    }

    private fun parseHex(value: String): ParsedValue? {
        if (!value.startsWith("0x", true)) {
            return null
        }

        val longValue = value.lowercase()
            .drop(2)
            .toLongOrNull(16)
            ?: return null
        return longValue.toInt() parseTo TypedValue.TYPE_INT_HEX
    }

    private val EMPTY_REF = ResStringPool.Ref(0xFFFFFFFFu)

    private interface XmlComponent {
        fun serialize(out: ByteArrayOutputStream)

        fun ByteArrayOutputStream.align4() {
            while (size() % 4 != 0) { write(0) }
        }

        fun OutputStream.writeUByte(value: UByte) {
            write(value.toInt())
        }

        fun OutputStream.writeUShort(value: UShort) {
            write(value.toInt() and 0xFF)
            write(value.toInt() shr 8 and 0xFF)
        }

        fun OutputStream.writeUInt(value: UInt) {
            write(value.toInt() and 0xFF)
            write(value.toInt() shr 8 and 0xFF)
            write(value.toInt() shr 16 and 0xFF)
            write(value.toInt() shr 24 and 0xFF)
        }
    }

    private class ResValue(
        val dataType: UByte, // uint8_t
        val data: UInt // uint32_t
    ) : XmlComponent {
        override fun serialize(out: ByteArrayOutputStream) {
            out.writeUShort(8u) // size=2+1+1+4
            out.writeUByte(0u) // Always set to 0
            out.writeUByte(dataType)
            out.writeUInt(data)
        }
    }

    private open class ResChunkHeader(
        val type: UShort, // uint16_t
        val headerSize: UShort, // uint16_t
        var size: UInt = 0u // uint32_t
    ) : XmlComponent {
        companion object {
            const val BASE_HEADER_SIZE = 2 + 2 + 4

            const val RES_NULL_TYPE: UShort = 0x0000u
            const val RES_STRING_POOL_TYPE: UShort = 0x0001u
            const val RES_TABLE_TYPE: UShort = 0x0002u
            const val RES_XML_TYPE: UShort = 0x0003u

            const val RES_XML_FIRST_CHUNK_TYPE: UShort = 0x0100u
            const val RES_XML_START_NAMESPACE_TYPE: UShort = 0x0100u
            const val RES_XML_END_NAMESPACE_TYPE: UShort = 0x0101u
            const val RES_XML_START_ELEMENT_TYPE: UShort = 0x0102u
            const val RES_XML_END_ELEMENT_TYPE: UShort = 0x0103u
            const val RES_XML_CDATA_TYPE: UShort = 0x0104u
            const val RES_XML_LAST_CHUNK_TYPE: UShort = 0x017fu
            const val RES_XML_RESOURCE_MAP_TYPE: UShort = 0x0180u

            const val RES_TABLE_PACKAGE_TYPE: UShort = 0x0200u
            const val RES_TABLE_TYPE_TYPE: UShort = 0x0201u
            const val RES_TABLE_TYPE_SPEC_TYPE: UShort = 0x0202u
            const val RES_TABLE_LIBRARY_TYPE: UShort = 0x0203u
            const val RES_TABLE_OVERLAYABLE_TYPE: UShort = 0x0204u
            const val RES_TABLE_OVERLAYABLE_POLICY_TYPE: UShort = 0x0205u
            const val RES_TABLE_STAGED_ALIAS_TYPE: UShort = 0x0206u
        }

        @CallSuper
        override fun serialize(out: ByteArrayOutputStream) {
            out.writeUShort(type)
            out.writeUShort(headerSize)
            out.writeUInt(size)
        }

        fun resize(size: Int) {
            this.size = headerSize + size.toUInt()
        }
    }

    private class ResXMLTree(
        val header: Header,
        val strings: ResStringPool,
        val ids: ResIdPool,
        val nodes: Array<ResXMLTree.Node>
    ) : XmlComponent {
        override fun serialize(out: ByteArrayOutputStream) {
            val body = ByteArrayOutputStream()
            strings.serialize(body)
            ids.serialize(body)
            nodes.forEach { node ->
                body.align4()
                node.serialize(body)
            }

            header.resize(body.size())
            header.serialize(out)
            body.writeTo(out)
        }

        class Header : ResChunkHeader(RES_XML_TYPE, BASE_HEADER_SIZE.toUShort())

        interface Ext : XmlComponent

        class Node(
            type: UShort,
            val comment: ResStringPool.Ref,
            val ext: Ext
        ) : XmlComponent {
            // 这里的headerSize包含Node中除Ext以外的所有数据的大小
            private val header = ResChunkHeader(type, (ResChunkHeader.BASE_HEADER_SIZE + 4 + 4).toUShort())

            override fun serialize(out: ByteArrayOutputStream) {
                val body = ByteArrayOutputStream()
                ext.serialize(body)

                header.resize(body.size())
                header.serialize(out)
                out.writeUInt(0u) // lineNumber=0
                comment.serialize(out)
                body.writeTo(out)
            }
        }

        class NamespaceExt(
            val prefix: ResStringPool.Ref,
            val uri: ResStringPool.Ref
        ) : Ext {
            override fun serialize(out: ByteArrayOutputStream) {
                prefix.serialize(out)
                uri.serialize(out)
            }
        }

        class StartElementExt(
            val namespace: ResStringPool.Ref,
            val name: ResStringPool.Ref,
            val attributeCount: UShort, // uint16_t
            val idIndex: UShort, // uint16_t
            val classIndex: UShort, // uint16_t
            val styleIndex: UShort, // uint16_t
            val attributes: Array<Attribute>
        ) : Ext {
            override fun serialize(out: ByteArrayOutputStream) {
                namespace.serialize(out)
                name.serialize(out)
                out.writeUShort(20u) // attributeStart=4*2+2*6
                out.writeUShort(20u) // attributeSize=4*3+(2+1+1+4)
                out.writeUShort(attributeCount)
                out.writeUShort(idIndex)
                out.writeUShort(classIndex)
                out.writeUShort(styleIndex)
                attributes.forEach { it.serialize(out) }
            }
        }

        class EndElementExt(
            val namespace: ResStringPool.Ref,
            val name: ResStringPool.Ref
        ) : Ext {
            override fun serialize(out: ByteArrayOutputStream) {
                namespace.serialize(out)
                name.serialize(out)
            }
        }

        class CdataExt(
            val data: ResStringPool.Ref,
            val typedData: ResValue
        ) : Ext {
            override fun serialize(out: ByteArrayOutputStream) {
                data.serialize(out)
                typedData.serialize(out)
            }
        }

        class Attribute(
            val namespace: ResStringPool.Ref,
            val name: ResStringPool.Ref,
            val rawValue: ResStringPool.Ref,
            val typedValue: ResValue
        ) : XmlComponent {
            override fun serialize(out: ByteArrayOutputStream) {
                namespace.serialize(out)
                name.serialize(out)
                rawValue.serialize(out)
                typedValue.serialize(out)
            }
        }
    }

    private class ResStringPool(
        val header: Header,
        val stringOffsets: UIntArray, // uint32_t
        val styleOffsets: UIntArray, // uint32_t
        val strings: Array<StringData>,
        val styles: Array<StyleData>
    ) : XmlComponent {
        override fun serialize(out: ByteArrayOutputStream) {
            val headerSize = header.headerSize
            val body = ByteArrayOutputStream()
            stringOffsets.forEach { body.writeUInt(it) }
            styleOffsets.forEach { body.writeUInt(it) }
            header.stringsStart = headerSize + body.size().toUInt()
            strings.forEach { it.serialize(body) }
            body.align4()
            header.stylesStart = headerSize + body.size().toUInt()
            styles.forEach { it.serialize(body) }
            body.align4()

            header.resize(body.size())
            header.serialize(out)
            body.writeTo(out)
        }

        class Header(
            val stringCount: UInt, // uint32_t
            val styleCount: UInt, // uint32_t
            val flags: UInt, // uint32_t
            var stringsStart: UInt = 0u, // uint32_t
            var stylesStart: UInt = 0u // uint32_t
        ) : ResChunkHeader(RES_STRING_POOL_TYPE, (BASE_HEADER_SIZE + 4 * 5).toUShort()) {
            override fun serialize(out: ByteArrayOutputStream) {
                super.serialize(out)
                out.writeUInt(stringCount)
                out.writeUInt(styleCount)
                out.writeUInt(flags)
                out.writeUInt(stringsStart)
                out.writeUInt(stylesStart)
            }

            object Flags {
                const val SORTED_FLAG = 1u // 1 << 0
                const val UTF8_FLAG = 256u // 1 << 8
            }
        }

        class Ref(
            val index: UInt // uint32_t
        ) : XmlComponent {
            override fun serialize(out: ByteArrayOutputStream) {
                out.writeUInt(index)
            }
        }

        class StringData(value: String) : XmlComponent {
            private val data: ByteArray
            val size: Int
                get() = data.size

            init {
                val utf8 = value.toByteArray(Charsets.UTF_8)
                val len16 = writeLength(value.length) // UTF-16 length
                val len8 = writeLength(utf8.size) // UTF-8 length

                val offset1 = len16.size
                val offset2 = offset1 + len8.size
                val offset3 = offset2 + utf8.size
                data = ByteArray(offset3 + 1)
                len16.copyInto(data)
                len8.copyInto(data, offset1)
                utf8.copyInto(data, offset2)
                data[data.lastIndex] = 0x00
            }

            override fun serialize(out: ByteArrayOutputStream) {
                out.write(data)
            }

            private fun writeLength(length: Int): ByteArray {
                require(length in 0..0x7FFF) {
                    "Length out of range: $length"
                }

                return if (length < 0x80) {
                    byteArrayOf(length.toByte())
                } else {
                    byteArrayOf(
                        ((length shr 8) or 0x80).toByte(),
                        (length and 0xFF).toByte()
                    )
                }
            }
        }

        class StyleData : XmlComponent {
            override fun serialize(out: ByteArrayOutputStream) {

            }
        }
    }

    private class ResIdPool(
        val header: Header,
        val resourceIds: UIntArray // uint32_t
    ) : XmlComponent {
        override fun serialize(out: ByteArrayOutputStream) {
            val body = ByteArrayOutputStream()
            resourceIds.forEach { body.writeUInt(it) }

            header.resize(body.size())
            header.serialize(out)
            body.writeTo(out)
        }

        class Header : ResChunkHeader(RES_XML_RESOURCE_MAP_TYPE, BASE_HEADER_SIZE.toUShort())
    }

    private fun compileAXML(xml: XmlElement): ByteArray {
        val strings = arrayListOf<ResStringPool.StringData>()
        val stringIndex = HashMap<String, ResStringPool.Ref>()
        fun compileString(str: String): ResStringPool.Ref {
            return stringIndex.getOrPut(str) {
                val idx = strings.size
                strings.add(ResStringPool.StringData(str))
                ResStringPool.Ref(idx.toUInt())
            }
        }

        val resources = arrayListOf<UInt>()
        fun compileResource(name: String, id: UInt): ResStringPool.Ref {
            val ref = compileString(name)
            val idx = ref.index.toInt()
            while (resources.size <= idx) { resources.add(0u) }
            resources[idx] = id
            return ref
        }

        val nodes = arrayListOf<ResXMLTree.Node>()
        fun handleElement(element: XmlElement) {
            val name = compileString(element.name!!)
            val attributes = element.attributes
                .sortedBy { it.attributeId }
                .map {
                    val namespace = it.namespace?.let { ns -> compileString(ns) }
                    val rawValue = compileString(it.value!!)
                    val dataType = it.valueType!!
                    var data = it.valueData!!.toUInt()
                    if (dataType == TypedValue.TYPE_STRING) {
                        data = rawValue.index
                    }

                    ResXMLTree.Attribute(
                        namespace = namespace ?: EMPTY_REF,
                        name = compileResource(it.name!!, it.attributeId.toUInt()),
                        rawValue = rawValue,
                        typedValue = ResValue(dataType.toUByte(), data)
                    )
                }.toTypedArray()
            nodes += ResXMLTree.Node(
                type = ResChunkHeader.RES_XML_START_ELEMENT_TYPE,
                comment = EMPTY_REF,
                ext = ResXMLTree.StartElementExt(
                    namespace = EMPTY_REF,
                    name = name,
                    attributeCount = attributes.size.toUShort(),
                    idIndex = 0u,
                    classIndex = 0u,
                    styleIndex = 0u,
                    attributes = attributes
                )
            )

            element.children.forEach(::handleElement)
            nodes += ResXMLTree.Node(
                type = ResChunkHeader.RES_XML_END_ELEMENT_TYPE,
                comment = EMPTY_REF,
                ext = ResXMLTree.EndElementExt(
                    namespace = EMPTY_REF,
                    name = name
                )
            )
        }
        handleElement(xml)

        var stringOffset = 0u
        val tree = ResXMLTree(
            header = ResXMLTree.Header(),
            strings = ResStringPool(
                ResStringPool.Header(
                    flags = ResStringPool.Header.Flags.UTF8_FLAG,
                    stringCount = strings.size.toUInt(),
                    styleCount = 0u
                ),
                stringOffsets = UIntArray(strings.size) {
                    val off = stringOffset
                    stringOffset += strings[it].size.toUInt()
                    off
                },
                styleOffsets = uintArrayOf(),
                strings = strings.toTypedArray(),
                styles = emptyArray()
            ),
            ids = ResIdPool(
                header = ResIdPool.Header(),
                resourceIds = resources.toUIntArray()
            ),
            nodes = nodes.toTypedArray()
        )
        return ByteArrayOutputStream().use {
            tree.serialize(it)
            it.toByteArray()
        }
    }
}