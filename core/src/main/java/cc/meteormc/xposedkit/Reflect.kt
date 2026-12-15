@file:Suppress("UNCHECKED_CAST")
@file:OptIn(ExperimentalContracts::class)

package cc.meteormc.xposedkit

import android.os.Build
import cc.meteormc.xposedkit.nativelib.NativeBridge
import cc.meteormc.xposedkit.util.UnsafeMemory
import org.lsposed.hiddenapibypass.HiddenApiBypass
import sun.misc.Unsafe
import java.lang.reflect.AccessibleObject
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.reflect.KClass

private val cache = WeakHashMap<Class<*>, Reflect<*>>()
private val theUnsafe by lazy {
    Unsafe::class.reflect.field("theUnsafe")!!.get<Unsafe>(null)
}

/**
 * Gets the [Reflect] instance for this Java class.
 */
val <T : Any> Class<T>.reflect: Reflect<T>
    get() = cache.getOrPut(this) { Reflect(this) } as Reflect<T>

/**
 * Runs [block] with [Reflect] for this class as the receiver.
 *
 * Use this overload to perform multiple reflection operations within a single scope.
 *
 * ```kotlin
 * obj.javaClass.reflect {
 *     method("load", String::class.java)
 *     field("state")
 * }
 * ```
 *
 * @param block operations to perform with [Reflect]
 * @return the [block] result
 */
inline fun <T : Any, R> Class<T>.reflect(block: Reflect<T>.() -> R): R {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }
    return reflect.run(block)
}

/**
 * Gets the [Reflect] instance for this Kotlin class.
 */
val <T : Any> KClass<T>.reflect: Reflect<T>
    get() = this.java.reflect

/**
 * Runs [block] with [Reflect] for this class as the receiver.
 *
 * Use this overload to perform multiple reflection operations within a single scope.
 *
 * ```kotlin
 * MyClass::class.reflect {
 *     method("load", String::class.java)
 *     field("state")
 * }
 * ```
 *
 * @param block operation to perform with [Reflect]
 * @return the [block] result
 */
inline fun <T : Any, R> KClass<T>.reflect(block: Reflect<T>.() -> R): R {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }
    return this.java.reflect(block)
}

/**
 * Gets the [Reflect] instance for the class resolved from this name.
 *
 * Supports fully qualified class names, primitive type names, array type names,
 * and nested-class names.
 *
 * ```kotlin
 * val reflect = "com.example.MyClass".reflect(classLoader)
 * ```
 *
 * @param classLoader the class loader used to resolve the class
 * @return the [Reflect] instance, or `null` if the class cannot be resolved
 */
fun String.reflect(classLoader: ClassLoader): Reflect<*>? {
    return classLoader.findReflect(this)
}

/**
 * Gets the typed [Reflect] instance for the class resolved from this name.
 *
 * This overload provides a typed [Reflect] reference.
 * The generic cast is unchecked, so make sure the resolved class is compatible with `T`.
 *
 * ```kotlin
 * val reflect = "com.example.MyClassLoader".reflectT<ClassLoader>(classLoader)
 * ```
 *
 * @param classLoader the class loader used to resolve the class
 * @return the typed [Reflect] instance, or `null` if the class cannot be resolved
 */
fun <T : Any> String.reflectT(classLoader: ClassLoader): Reflect<T>? {
    return classLoader.findReflect(this) as Reflect<T>?
}

/**
 * Runs [block] with [Reflect] for the class resolved from this name as the receiver.
 *
 * ```kotlin
 * "com.example.MyClass".reflect(classLoader) {
 *     method("load", String::class.java)
 *     field("state")
 * }
 * ```
 *
 * @param classLoader the class loader used to resolve the class
 * @param block operation to perform with [Reflect]
 * @return the [block] result, or `null` when the class cannot be resolved
 */
inline fun <R> String.reflect(classLoader: ClassLoader, block: Reflect<*>.() -> R): R? {
    contract {
        callsInPlace(block, InvocationKind.AT_MOST_ONCE)
    }
    return reflect(classLoader)?.run(block)
}

/**
 * Runs [block] with typed [Reflect] for the class resolved from this name as the receiver.
 *
 * ```kotlin
 * val clazz = "com.example.MyClassLoader".reflectT<ClassLoader, Reflect<*>>(classLoader) {
 *     "com.example.MyClass".reflect(singleton!!)
 * }
 * ```
 *
 * @param classLoader the class loader used to resolve the class
 * @param block operation to perform with [Reflect]
 * @return the [block] result, or `null` when the class cannot be resolved
 */
inline fun <T : Any, R> String.reflectT(classLoader: ClassLoader, block: Reflect<T>.() -> R): R? {
    contract {
        callsInPlace(block, InvocationKind.AT_MOST_ONCE)
    }
    return reflectT<T>(classLoader)?.run(block)
}

private fun ClassLoader.findReflect(className: String): Reflect<*>? {
    fun getPrimitiveType(name: String) = when (name) {
        "boolean" -> Boolean::class.javaPrimitiveType
        "char" -> Char::class.javaPrimitiveType
        "byte" -> Byte::class.javaPrimitiveType
        "short" -> Short::class.javaPrimitiveType
        "int" -> Int::class.javaPrimitiveType
        "float" -> Float::class.javaPrimitiveType
        "long" -> Long::class.javaPrimitiveType
        "double" -> Double::class.javaPrimitiveType
        "void" -> Void::class.javaPrimitiveType
        else -> null
    }

    var className = className.replace('/', '.').filterNot { it.isWhitespace() }

    val primitiveType = getPrimitiveType(className)
    if (primitiveType != null) {
        return primitiveType.reflect
    }

    if (className.endsWith("[]")) {
        var dimension = 0
        var type = className
        while (type.endsWith("[]")) {
            dimension++
            type = type.dropLast(2)
        }

        if (type.isBlank()) {
            return null
        }

        type = getPrimitiveType(type)?.name ?: "L$type;".replace('.', '/')
        className = "[".repeat(dimension) + type
    }

    try {
        return loadClass(className).reflect
    } catch (e: ClassNotFoundException) {
        repeat(10) {
            val lastDot = className.lastIndexOf('.')
            if (lastDot == -1) {
                return null
            }

            className = className.replaceRange(lastDot, lastDot + 1, "$")
            try {
                return loadClass(className).reflect
            } catch (_: ClassNotFoundException) {

            }
        }
    }

    return null
}

/**
 * A cached, convenience-oriented reflection facade for a [Class].
 *
 * Example:
 *
 * ```kotlin
 * val reflect = MyClass::class.reflect
 * val constructor = reflect.constructor(String::class.java)
 * val constructors = reflect.constructors
 * val method = reflect.method("method")
 * val declaredMethods = reflect.declaredMethods
 * val field = reflect.field(Int::class.javaPrimitiveType!!)
 * ```
 *
 * @param T type of the class
 * @property type represented class
 */
class Reflect<T : Any>(val type: Class<T>) {
    private val nestedClassCache = mutableMapOf<Any, Class<*>?>()
    private val constructorCache = mutableMapOf<Any, Constructor<*>?>()
    private val methodCache = mutableMapOf<Any, Method?>()
    private val fieldCache = mutableMapOf<Any, Field?>()

    val singleton by lazy {
        runCatching {
            type.getDeclaredField("INSTANCE")
        }.getOrNull()?.takeIf {
            Modifier.isStatic(it.modifiers)
        }?.get<T>(null)
    }

    fun nestedClass(name: String) = nestedClassCache.getOrPut(name) {
        findRecursive {
            it.declaredClasses.firstOrNull { clazz ->
                clazz.name == "${type.name}$$name"
            }
        }
    }

    inline val nestedClasses
        get() = type.classes.toList()

    inline val declaredNestedClasses
        get() = type.declaredClasses.toList()

    fun constructor(vararg paramTypes: Class<*>) = constructorCache.getOrPut(getParametersString(*paramTypes)) {
        runCatching {
            type.getDeclaredConstructor(*paramTypes)
        }.getOrElse {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { HiddenApiBypass.getDeclaredConstructor(type, *paramTypes) }.getOrNull()
            } else {
                null
            }
        }?.setAccessible()
    } as? Constructor<T>

    fun constructor(matcher: ConstructorMatcher) = constructorCache.getOrPut(matcher) {
        if (!matcher.isHidden || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            declaredConstructors
        } else {
            HiddenApiBypass.getDeclaredMethods(type).filterIsInstance<Constructor<*>>()
        }.firstOrNull {
            matcher.matches(it)
        }?.setAccessible()
    } as? Constructor<T>

    inline fun constructor(matcher: ConstructorMatcher.() -> Unit): Constructor<T>? {
        contract {
            callsInPlace(matcher, InvocationKind.EXACTLY_ONCE)
        }
        return constructor(ConstructorMatcher().apply(matcher))
    }

    inline val constructors
        get() = type.constructors.setAccessible()

    inline val declaredConstructors
        get() = type.declaredConstructors.map {
            (it as Constructor<T>).setAccessible()
        }

    fun method(name: String) = methodCache.getOrPut("$name[*]") {
        method(name, *emptyArray<Class<*>>())?.let {
            return@getOrPut it
        }

        method {
            this.name = name
        }
    }

    fun method(vararg paramTypes: Class<*>?) = methodCache.getOrPut(getParametersString(*paramTypes) + "[*]") {
        method {
            this.paramTypes = paramTypes
        }
    }

    fun method(name: String, vararg paramTypes: Class<*>) = methodCache.getOrPut(name + getParametersString(*paramTypes)) {
        findRecursive {
            runCatching {
                it.getDeclaredMethod(name, *paramTypes)
            }.getOrElse { _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { HiddenApiBypass.getDeclaredMethod(it, name, *paramTypes) }.getOrNull()
                } else {
                    null
                }
            }
        }?.setAccessible()
    }

    fun method(matcher: MethodMatcher) = methodCache.getOrPut(matcher) {
        findRecursive {
            if (!matcher.isHidden || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                declaredMethods
            } else {
                HiddenApiBypass.getDeclaredMethods(type).filterIsInstance<Method>()
            }.firstOrNull {
                matcher.matches(it)
            }
        }?.setAccessible()
    }

    inline fun method(matcher: MethodMatcher.() -> Unit): Method? {
        contract {
            callsInPlace(matcher, InvocationKind.EXACTLY_ONCE)
        }
        return method(MethodMatcher().apply(matcher))
    }

    inline val methods
        get() = type.methods.setAccessible()

    inline val declaredMethods
        get() = type.declaredMethods.setAccessible()

    fun field(name: String) = fieldCache.getOrPut(name) {
        findRecursive {
            runCatching {
                it.getDeclaredField(name)
            }.getOrElse { _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val fields = HiddenApiBypass.getStaticFields(it) + HiddenApiBypass.getInstanceFields(it)
                    fields.firstOrNull { field -> field.name == name }
                } else {
                    null
                }
            }
        }?.setAccessible()
    }

    fun field(type: Class<*>) = fieldCache.getOrPut(type) {
        findRecursive {
            it.declaredFields.singleOrNull { field ->
                field.type == type
            }
        }?.setAccessible()
    }

    fun field(matcher: FieldMatcher) = fieldCache.getOrPut(matcher) {
        findRecursive {
            if (!matcher.isHidden || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                declaredFields
            } else {
                HiddenApiBypass.getStaticFields(type) + HiddenApiBypass.getInstanceFields(type)
            }.firstOrNull {
                matcher.matches(it)
            }
        }?.setAccessible()
    }

    inline fun field(matcher: FieldMatcher.() -> Unit): Field? {
        contract {
            callsInPlace(matcher, InvocationKind.EXACTLY_ONCE)
        }
        return field(FieldMatcher().apply(matcher))
    }

    inline val fields
        get() = type.fields.setAccessible()

    inline val declaredFields
        get() = type.declaredFields.setAccessible()

    private fun getParametersString(vararg clazzes: Class<*>?): String {
        return "(${clazzes.joinToString(",") { it?.name ?: "null" }})"
    }

    private inline fun <R> findRecursive(func: (clazz: Class<*>) -> R?): R? {
        var superClass: Class<*> = type
        do {
            func(superClass)?.let { return it }
        } while ((superClass.getSuperclass()?.also { superClass = it }) != null)
        return null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Reflect<*>) return false
        if (type != other.type) return false
        return true
    }

    override fun hashCode(): Int {
        return type.hashCode()
    }

    override fun toString(): String {
        return "Reflect{${type.name}}"
    }

    sealed class MemberMatcher {
        var name: String? = null

        var modifiers: Int? = null

        var annotations: Array<out Class<*>>? = null

        var isSynthetic: Boolean? = null

        var isHidden: Boolean = false

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is MemberMatcher) return false

            if (name != other.name) return false
            if (modifiers != other.modifiers) return false
            if (!annotations.contentEquals(other.annotations)) return false
            if (isSynthetic != other.isSynthetic) return false
            if (isHidden != other.isHidden) return false

            return true
        }

        override fun hashCode(): Int {
            var result = name.hashCode()
            result = 31 * result + (modifiers ?: 0)
            result = 31 * result + (annotations?.contentHashCode() ?: 0)
            result = 31 * result + isSynthetic.hashCode()
            return result
        }

        protected infix fun Int.matchesModifiers(modifiers: Int): Boolean {
            return (modifiers and this) == this
        }

        protected infix fun Array<out Class<*>>.containsAllAnnotations(annotations: Array<Annotation>): Boolean {
            val list = this.toList()
            return annotations.map { it.javaClass }.containsAll(list)
        }

        protected infix fun <T> Array<out T>?.contentEqualsWithoutNull(other: Array<out T>?): Boolean {
            if (this === other) return true
            if (this == null || other == null) return false
            if (size != other.size) return false
            return indices.all { i ->
                this[i] == null || this[i] == other[i]
            }
        }
    }

    sealed class ExecutableMatcher : MemberMatcher() {
        var paramTypes: Array<out Class<*>?>? = null

        var paramCount: Int? = null

        var exceptionTypes: Array<out Class<*>>? = null

        var isVarArgs: Boolean? = null

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ExecutableMatcher) return false
            if (!super.equals(other)) return false

            if (!paramTypes.contentEquals(other.paramTypes)) return false
            if (paramCount != other.paramCount) return false
            if (!exceptionTypes.contentEquals(other.exceptionTypes)) return false
            if (isVarArgs != other.isVarArgs) return false

            return true
        }

        override fun hashCode(): Int {
            var result = super.hashCode()
            result = 31 * result + (paramTypes?.contentHashCode() ?: 0)
            result = 31 * result + (paramCount ?: 0)
            result = 31 * result + (exceptionTypes?.contentHashCode() ?: 0)
            result = 31 * result + isVarArgs.hashCode()
            return result
        }
    }

    class ConstructorMatcher : ExecutableMatcher() {
        fun matches(constructor: Constructor<*>): Boolean {
            if (name != null && name != constructor.name) return false
            if (modifiers != null && !modifiers!!.matchesModifiers(constructor.modifiers)) return false
            if (annotations != null && !annotations!!.containsAllAnnotations(constructor.annotations)) return false
            if (paramTypes != null && !paramTypes.contentEqualsWithoutNull(constructor.parameterTypes)) return false
            if (paramCount != null && paramCount != constructor.parameterTypes.size) return false
            if (exceptionTypes != null && !exceptionTypes!!.any { it in constructor.exceptionTypes }) return false
            if (isSynthetic != null && isSynthetic != constructor.isSynthetic) return false
            if (isVarArgs != null && isVarArgs != constructor.isVarArgs) return false
            return true
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ConstructorMatcher) return false
            if (!super.equals(other)) return false
            return true
        }

        override fun hashCode(): Int {
            return super.hashCode() * 31
        }
    }

    class MethodMatcher : ExecutableMatcher() {
        var returnType: Class<*>? = null

        var isBridge: Boolean? = null

        var isDefault: Boolean? = null

        fun matches(method: Method): Boolean {
            if (name != null && name != method.name) return false
            if (modifiers != null && !modifiers!!.matchesModifiers(method.modifiers)) return false
            if (annotations != null && !annotations!!.containsAllAnnotations(method.annotations)) return false
            if (paramTypes != null && !paramTypes.contentEqualsWithoutNull(method.parameterTypes)) return false
            if (paramCount != null && paramCount != method.parameterTypes.size) return false
            if (exceptionTypes != null && !exceptionTypes!!.any { it in method.exceptionTypes }) return false
            if (returnType != null && returnType != method.returnType) return false
            if (isSynthetic != null && isSynthetic != method.isSynthetic) return false
            if (isVarArgs != null && isVarArgs != method.isVarArgs) return false
            if (isBridge != null && isBridge != method.isBridge) return false
            if (isDefault != null && isDefault != method.isDefault) return false
            return true
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is MethodMatcher) return false
            if (!super.equals(other)) return false

            if (returnType != other.returnType) return false
            if (isBridge != other.isBridge) return false
            if (isDefault != other.isDefault) return false

            return true
        }

        override fun hashCode(): Int {
            var result = super.hashCode()
            result = 31 * result + returnType.hashCode()
            result = 31 * result + isBridge.hashCode()
            result = 31 * result + isDefault.hashCode()
            return result
        }
    }

    class FieldMatcher : MemberMatcher() {
        var type: Class<*>? = null

        var isEnumConstant: Boolean? = null

        fun matches(field: Field): Boolean {
            if (name != null && name != field.name) return false
            if (modifiers != null && !modifiers!!.matchesModifiers(field.modifiers)) return false
            if (annotations != null && !annotations!!.containsAllAnnotations(field.annotations)) return false
            if (type != null && type != field.type) return false
            if (isSynthetic != null && isSynthetic != field.isSynthetic) return false
            if (isEnumConstant != null && isEnumConstant != field.isEnumConstant) return false
            return true
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is FieldMatcher) return false
            if (!super.equals(other)) return false

            if (type != other.type) return false
            if (isEnumConstant != other.isEnumConstant) return false

            return true
        }

        override fun hashCode(): Int {
            var result = super.hashCode()
            result = 31 * result + type.hashCode()
            result = 31 * result + isEnumConstant.hashCode()
            return result
        }
    }
}

/**
 * Gets the JVM type descriptor for this class.
 *
 * For example:
 * - `String::class.java.descriptor()` produces `Ljava/lang/String;`
 * - `Byte::class.java.descriptor()` produces `B`
 * - `arrayOf<Any>()::class.java.descriptor()` produces `[Ljava/lang/Object;`,
 * - `arrayOf(arrayOf(intArrayOf()))::class.java.descriptor()` produces `[[[I`.
 *
 * @receiver the target [Class]
 * @return the JVM descriptor of the class
 */
fun Class<*>.descriptor(): String {
    if (isPrimitive) {
        return when (this) {
            Boolean::class.javaPrimitiveType -> "Z"
            Char::class.java -> "C"
            Byte::class.javaPrimitiveType -> "B"
            Short::class.javaPrimitiveType -> "S"
            Int::class.javaPrimitiveType -> "I"
            Float::class.javaPrimitiveType -> "F"
            Long::class.javaPrimitiveType -> "J"
            Double::class.javaPrimitiveType -> "D"
            Void::class.javaPrimitiveType -> "V"
            else -> null
        }!!
    }

    val name = name.replace('.', '/')
    if (isArray) return name
    return "L$name;"
}

/**
 * Gets the JVM descriptor for this member.
 *
 * Constructors and methods use the JVM executable
 * form `(parameter)return`, constructors have the `void` return descriptor.
 * Fields are represented by their field type descriptor.
 *
 * @receiver the target [Member]
 * @return the JVM descriptor of the member
 * @throws IllegalArgumentException if the member is neither a constructor, method, nor field
 */
fun Member.descriptor(): String {
    if (this is Field) {
        return type.descriptor()
    }

    val parameterTypes: Array<Class<*>>
    val returnType: Class<*>
    when (this) {
        is Constructor<*> -> {
            parameterTypes = this.parameterTypes
            returnType = Void.TYPE
        }
        is Method -> {
            parameterTypes = this.parameterTypes
            returnType = this.returnType
        }
        else -> {
            throw IllegalArgumentException("Unsupported member type: ${this::class.java.name}")
        }
    }
    return "(${parameterTypes.joinToString("") { it.descriptor() }})${returnType.descriptor()}"
}

/**
 * Gets the DEX-style reference string for this member.
 *
 * Examples:
 * - **Constructor**: Lcom/example/Person;-><init>()V
 * - **Method**: Lcom/example/Person;->foo(Ljava/lang/String;)V
 * - **Field**: Lcom/example/Person;->bar:I
 *
 * @receiver the target [Member]
 * @return the DEX-style reference of the member
 */
fun Member.dexReference(): String {
    val name = if (this is Constructor<*>) "<init>" else name
    var descriptor = descriptor()
    if (this is Field) {
        descriptor = ":$descriptor"
    }

    return "${declaringClass.descriptor()}->$name$descriptor"
}

/**
 * Allocates an instance of the specified class
 * without invoking its constructor.
 *
 * The returned object is not initialized by any constructor,
 * so its fields retain the runtime's allocation-time defaults
 * unless initialized by other means.
 *
 * @receiver the class to allocate an instance of
 * @return an uninitialized instance
 * @throws IllegalStateException if [NativeBridge] is unavailable
 */
fun <T : Any> Class<T>.allocate(): T {
    if (!NativeBridge.isAvailable) {
        throw IllegalStateException("NativeBridge is not available!")
    }

    return NativeBridge.AllocObject<T>(this)
}

/**
 * Scans all live instances of the specified class in the JVM heap.
 *
 * Returned instance references are strong references.
 * Keeping the returned results reachable also keeps the returned instances reachable,
 * so the caller should release its references promptly.
 *
 * @receiver the class whose instances are to be found
 * @param assignable whether instances of subclasses should be included
 * @return a snapshot list of matching instances
 */
fun <T : Any> Class<T>.findInstances(assignable: Boolean = true): List<T> {
    return XposedKit.engine.scanInstances(this, assignable).toList()
}

/**
 * Deoptimizes a constructor in case hooked callee is not called because of inline.
 *
 * @receiver the constructor to deoptimize
 * @return whether deoptimization succeeded
 */
fun Constructor<*>.deoptimize(): Boolean {
    return XposedKit.engine.deoptimize(this)
}

/**
 * Creates a new instance using the constructor with [args].
 *
 * @receiver the constructor to invoke
 * @param args the arguments passed to the constructor
 * @return a new instance of type [T]
 */
fun <T : Any> Constructor<*>.new(vararg args: Any?): T {
    return this.setAccessible().newInstance(*args) as T
}

/**
 * Invokes the constructor on the specified instance.
 *
 * @receiver the constructor to invoke
 * @param obj the instance on which the constructor is invoked
 * @param args the arguments passed to the constructor
 * @return [obj]
 */
fun <T : Any> Constructor<*>.call(obj: T, vararg args: Any?): T {
    setAccessible()
    XposedKit.engine.invokeSpecial(this, obj, *args)
    return obj
}

/**
 * Invokes the original constructor on the specified instance.
 *
 * @receiver the constructor to invoke
 * @param obj the instance on which the constructor is invoked
 * @param args the arguments passed to the constructor
 * @return [obj]
 */
fun <T : Any> Constructor<*>.callOriginal(obj: T, vararg args: Any?): T {
    setAccessible()
    XposedKit.engine.invokeOriginal(this, obj, *args)
    return obj
}

/**
 * Deoptimizes a method in case hooked callee is not called because of inline.
 *
 * @receiver the method to deoptimize
 * @return whether deoptimization succeeded
 */
fun Method.deoptimize(): Boolean {
    return XposedKit.engine.deoptimize(this)
}

/**
 * Invokes the method on the specified instance.
 *
 * @receiver the method to invoke
 * @param obj the instance on which the method is invoked, or `null` for static methods
 * @param args the arguments passed to the method
 * @return the value returned by the invoked method
 */
fun <T> Method.call(obj: Any?, vararg args: Any?): T {
    return this.setAccessible().invoke(obj, *args) as T
}

/**
 * Invokes the original method on the specified instance.
 *
 * @receiver the method to invoke
 * @param obj the instance on which the method is invoked, or `null` for static methods
 * @param args the arguments passed to the method
 * @return the value returned by the invoked method
 */
fun <T> Method.callOriginal(obj: Any?, vararg args: Any?): T {
    setAccessible()
    return XposedKit.engine.invokeOriginal(this, obj, *args) as T
}

/**
 * Invokes the special (non-virtual) method on the specified instance.
 *
 * @receiver the method to invoke
 * @param obj the instance on which the method is invoked
 * @param args the arguments passed to the method
 * @return the value returned by the invoked method
 */
fun <T> Method.callSpecial(obj: Any, vararg args: Any?): T {
    setAccessible()
    return XposedKit.engine.invokeSpecial(this, obj, *args) as T
}

/**
 * Gets the value of the field.
 *
 * @receiver the target field
 * @param obj the instance on which the field is accessed, or `null` for static fields
 * @return the field value
 */
fun <T> Field.get(obj: Any?): T {
    return this.setAccessible()[obj] as T
}

/**
 * Sets the value of the field.
 *
 * If direct reflection access fails or the field is a `static final` field
 * on Android 17 (API 37) and later, falls back to [Unsafe] to write directly
 * to the field's memory location.
 *
 * @receiver the target field
 * @param obj the instance on which the field is accessed, or `null` for static fields
 * @param value the new value to assign to the field
 */
fun Field.put(obj: Any?, value: Any?) {
    this.setAccessible()
    val isStatic = Modifier.isStatic(modifiers)
    val isVolatile = Modifier.isVolatile(modifiers)
    // 从 Android 17 的第一个 Beta 开始 无法通过反射修改 static final 的字段
    // https://android-developers.googleblog.com/2026/02/the-first-beta-of-android-17.html
    if (
        !(isStatic && Modifier.isFinal(modifiers)) ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA ||
        (Build.VERSION.SDK_INT == Build.VERSION_CODES.BAKLAVA && Build.VERSION.PREVIEW_SDK_INT < 1)
    ) {
        try {
            this[obj] = value
            return
        } catch (_: IllegalAccessException) {

        }
    }

    // 提前解析字段以便读取正确的偏移量
    runCatching { get(obj) }
    val base = if (isStatic) declaringClass else obj
    val offset = Field::class.java.reflect.field("offset")!!.get<Long>(this)
    when (type) {
        Boolean::class.javaPrimitiveType -> {
            value!! as Boolean
            if (!isVolatile) {
                theUnsafe.putBoolean(base, offset, value)
            } else {
                UnsafeMemory.putInt8Volatile(theUnsafe, base, offset, if (value) 1u else 0u)
            }
        }
        Byte::class.javaPrimitiveType -> {
            value!! as Byte
            if (!isVolatile) {
                theUnsafe.putByte(base, offset, value)
            } else {
                UnsafeMemory.putInt8Volatile(theUnsafe, base, offset, value.toUByte())
            }
        }
        Char::class.javaPrimitiveType -> {
            value!! as Char
            if (!isVolatile) {
                theUnsafe.putChar(base, offset, value)
            } else {
                UnsafeMemory.putInt16Volatile(theUnsafe, base, offset, value.code.toUShort())
            }
        }
        Short::class.javaPrimitiveType -> {
            value!! as Short
            if (!isVolatile) {
                theUnsafe.putShort(base, offset, value)
            } else {
                UnsafeMemory.putInt16Volatile(theUnsafe, base, offset, value.toUShort())
            }
        }
        Int::class.javaPrimitiveType -> {
            value!! as Int
            if (!isVolatile) {
                theUnsafe.putInt(base, offset, value)
            } else {
                theUnsafe.putIntVolatile(base, offset, value)
            }
        }
        Long::class.javaPrimitiveType -> {
            value!! as Long
            if (!isVolatile) {
                theUnsafe.putLong(base, offset, value)
            } else {
                theUnsafe.putLongVolatile(base, offset, value)
            }
        }
        Double::class.javaPrimitiveType -> {
            value!! as Double
            if (!isVolatile) {
                theUnsafe.putDouble(base, offset, value)
            } else {
                theUnsafe.putLongVolatile(base, offset, value.toRawBits())
            }
        }
        Float::class.javaPrimitiveType -> {
            value!! as Float
            if (!isVolatile) {
                theUnsafe.putFloat(base, offset, value)
            } else {
                theUnsafe.putIntVolatile(base, offset, value.toRawBits())
            }
        }
        else -> {
            if (!isVolatile) {
                theUnsafe.putObject(base, offset, value)
            } else {
                theUnsafe.putObjectVolatile(base, offset, value)
            }
        }
    }
}

@PublishedApi
internal fun <T : AccessibleObject> T.setAccessible(): T {
    isAccessible = true
    return this
}

@PublishedApi
internal fun <T : AccessibleObject> Array<T>.setAccessible(): List<T> {
    return this.map { it.setAccessible() }
}