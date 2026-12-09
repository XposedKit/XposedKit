package cc.meteormc.xposedkit

import android.app.Application
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageParser
import android.content.pm.ProviderInfo
import android.content.pm.ServiceInfo
import android.content.res.ApkAssets
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.DisplayMetrics
import cc.meteormc.xposedkit.engine.Engine
import cc.meteormc.xposedkit.hook.HookType
import cc.meteormc.xposedkit.hook.InvokeCallback
import cc.meteormc.xposedkit.nativelib.NativeBridge
import cc.meteormc.xposedkit.provider.RemoteFileProvider
import cc.meteormc.xposedkit.provider.RemotePreferencesProvider
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * XposedKit 的核心类
 */
object XposedKit {
    private const val TAG = "XposedKit"

    /* ========== Flags ========== */

    /** 框架支持 hook 系统进程的标记 */
    const val PROP_CAP_SYSTEM = 1L
    /** 框架支持远程数据访问的标记 */
    const val PROP_CAP_REMOTE = 1L shl 1
    /** 框架启用 API 调用保护的标记 */
    const val PROP_API_PROTECTION = 1L shl 2

    /* ========== Config ========== */

    /** 最多可记录的 [XLog] 日志条数 */
    var maxLogRecords = 1024
    /** 是否在 Native 库加载失败时发出警告 */
    var warnOnMissingNative = false

    internal lateinit var engine: Engine
    private val attachedApplications = WeakHashMap<String, Application>()
    private val appAttachListeners = ConcurrentHashMap<String, MutableSet<(Application) -> Unit>>()

    internal fun init(engine: Engine) {
        this.engine = engine

        // 提前加载模块实现 以便执行一些自定义逻辑
        val module = moduleInstance
        XLog.d(TAG, "Found XposedModule implementation: ${module::class.java.name}")
        XLog.d(TAG, "Initializing XposedKit with engine: ${engine::class.java.name}")
        if (NativeBridge.isAvailable) {
            NativeBridge.Init()
        } else {
            val exception = NativeBridge.getException()
            if (warnOnMissingNative && exception is UnsatisfiedLinkError) {
                XLog.w(
                    TAG,
                    "Unable to load XposedKit native library. " +
                            "Make sure the native library for the current ABI is included " +
                            "and libxposedkit.so has not been excluded, " +
                            "some features may not work properly!",
                    exception
                )
            }
        }
    }

    internal fun prepare() {
        engine.hook(
            Application::class.reflect.method("attach")!!,
            HookType.AFTER,
            InvokeCallback.PRIORITY_HIGHEST
        ) {
            onApplicationAttached(it.instance())
        }
    }

    internal fun onApplicationAttached(application: Application) {
        attachedApplications[application.packageName] = application
        val listeners = appAttachListeners.remove(application.packageName) ?: return
        synchronized(listeners) {
            listeners.toList()
        }.forEach { listener ->
            listener(application)
        }
    }

    internal inline fun <T> withModule(block: XposedModule.() -> T): T {
        return block(moduleInstance)
    }

    /**
     * 获取运行时 Xposed API 版本
     */
    val apiVersion
        get() = engine.getApiVersion()

    /**
     * 获取当前 Xposed 框架名称
     */
    val frameworkName
        get() = engine.getFrameworkName()

    /**
     * 获取当前 Xposed 框架版本名
     */
    val frameworkVersion
        get() = engine.getFrameworkVersion()

    /**
     * 获取当前 Xposed 框架版本号
     */
    val frameworkVersionCode
        get() = engine.getFrameworkVersionCode()

    /**
     * 获取当前 Xposed 框架属性
     *
     * @see PROP_CAP_SYSTEM
     * @see PROP_CAP_REMOTE
     * @see PROP_API_PROTECTION
     */
    val frameworkProperties
        get() = engine.getFrameworkProperties()

    /**
     * 获取模块的APK文件路径
     */
    val moduleSource
        get() = engine.getModuleSource()

    /**
     * 获取模块的 [ApplicationInfo] 实例
     */
    val moduleAppInfo
        get() = engine.getModuleAppInfo()

    /**
     * 获取模块的 [PackageInfo] 实例
     */
    val modulePackageInfo by lazy {
        val pkg = parsedModulePackage
        PackageInfo().apply {
            packageName = pkg.packageName
            splitNames = pkg.splitNames
            versionName = pkg.mVersionName
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                versionCode = pkg.mVersionCode
            } else {
                longVersionCode = (pkg.mVersionCodeMajor.toLong() shl 32) or (pkg.mVersionCode.toLong() and 0xFFFFFFFFL)
            }

            baseRevisionCode = pkg.baseRevisionCode
            splitRevisionCodes = pkg.splitRevisionCodes
            sharedUserId = pkg.mSharedUserId
            sharedUserLabel = pkg.mSharedUserLabel
            installLocation = pkg.installLocation
            applicationInfo = ApplicationInfo(pkg.applicationInfo).apply { metaData = pkg.mAppMetaData }
            configPreferences = pkg.configPreferences?.toTypedArray()
            reqFeatures = pkg.reqFeatures?.toTypedArray()
            featureGroups = pkg.featureGroups?.toTypedArray()

            fun <T : ComponentInfo> T.copyInfo(from: PackageParser.Component) : T {
                applicationInfo = this@apply.applicationInfo
                metaData = from.metaData
                return this
            }
            activities = pkg.activities.map { ActivityInfo(it.info).copyInfo(it) }.toTypedArray()
            receivers = pkg.receivers.map { ActivityInfo(it.info).copyInfo(it) }.toTypedArray()
            services = pkg.services.map { ServiceInfo(it.info).copyInfo(it) }.toTypedArray()
            providers = pkg.providers.map { ProviderInfo(it.info).copyInfo(it) }.toTypedArray()
            instrumentation = pkg.instrumentation.map { it.info }.toTypedArray()
            permissions = pkg.permissions.map { it.info }.toTypedArray()
            requestedPermissions = pkg.requestedPermissions.toTypedArray()
        }
    }

    /**
     * 获取模块的包名
     */
    val modulePackageName
        get() = parsedModulePackage.packageName!!

    /**
     * 获取远程的 [SharedPreferences]
     */
    val remotePreferences by lazy {
        object : RemotePreferencesProvider {
            override fun get(name: String): SharedPreferences {
                return engine.getRemotePrefs(name)
            }
        }
    }

    /**
     * 获取远程文件
     */
    val remoteFile by lazy {
        object : RemoteFileProvider {
            override fun get(name: String): ParcelFileDescriptor {
                return engine.getRemoteFile(name)
            }

            override fun files(): List<String> {
                return engine.getRemoteFiles()
            }
        }
    }

    /**
     * 获取模块的 [XposedModule] 对象
     */
    internal val moduleInstance by lazy {
        val classLoader = javaClass.classLoader!!
        // ServiceLoader 不能直接适配 kotlin 的单例类, 所以改为自己实现
        // val services = ServiceLoader.load(XposedModule::class.java, classLoader)
        val services = classLoader
            .getResourceAsStream("META-INF/services/${XposedModule::class.java.name}")
            .bufferedReader()
            .readLines()
            .filter { it.isNotBlank() }

        if (services.isEmpty()) {
            throw IllegalStateException("No XposedModule implementation found!")
        }

        var result: XposedModule? = null
        for (service in services) {
            if (result != null) {
                XLog.w(TAG, "Multiple XposedModule implementations found, ignoring $service")
                continue
            }

            val reflect = service.reflectT<XposedModule>(classLoader)
            if (reflect == null) {
                XLog.w(TAG, "XposedModule implementation $service not found, skipping it")
                continue
            }

            result = reflect.singleton ?: reflect.constructor()?.new()
            if (result == null) {
                XLog.w(TAG, "XposedModule implementation $service does not have a no-arg constructor, skipping it")
            }
        }

        result ?: throw IllegalStateException("No valid XposedModule implementation found!")
    }

    /**
     * 获取解析的模块 [PackageParser.Package] 实例
     */
    internal val parsedModulePackage by lazy {
        val source = File(moduleSource).parentFile
        try {
            PackageParser().parsePackage(source, 0).apply {
                applicationInfo.sourceDir = moduleSource
                applicationInfo.publicSourceDir = applicationInfo.sourceDir
            }
        } catch (e: PackageParser.PackageParserException) {
            throw IllegalStateException("Failed to parse module package!", e)
        }
    }

    /**
     * 创建一个用于模块的 [Resources] 实例
     *
     * @param metrics 指定一个 DisplayMetrics
     * @param config 指定一个 Configuration
     * @param copyFrom 提供额外资源覆盖层的 AssetManager 参考
     * @return 一个可用于读取模块资源的 Resources
     */
    fun createModuleResources(
        metrics: DisplayMetrics? = null,
        config: Configuration? = null,
        copyFrom: AssetManager? = null
    ): Resources {
        val am = AssetManager::class.reflect { constructor()!!.new<AssetManager>() }
        @Suppress("DEPRECATION")
        val resources = Resources(am, metrics, config)
        addAssetPathToResources(resources, moduleSource)

        // Android 12+ 引入了 Fabricated Runtime Resources Overlay (FRRO) 机制
        // 然而手动创建的 AssetManager 并不会自动注册 FRRO 资源
        // 必须从另一个 AssetManager 中获取这些资源并手动添加到 AssetPath 中
        if (copyFrom != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val assets = AssetManager::class.reflect {
                method("getApkAssets")!!.call<Array<ApkAssets>>(copyFrom)
            }

            for (asset in assets) {
                val path = asset.assetPath
                if (!path.endsWith(".frro")) continue

                // 必须使用 addOverlayPath, 否则不生效
                // addAssetPathToResources(resources, path)
                AssetManager::class.reflect {
                    method("addOverlayPath")!!.call<Int>(am, path)
                }
            }
        }

        return resources
    }

    /**
     * 将指定的资源路径添加到一个 [Resources] 实例中
     *
     * @param resources 资源对象
     * @param path 资源路径
     */
    fun addAssetPathToResources(resources: Resources, path: String) {
        AssetManager::class.reflect {
            method("addAssetPath")!!.call<Int>(resources.assets, path)
        }
    }

    /**
     * 注册一个应用附加监听器
     *
     * 当指定包名的应用被附加时回调，且只会执行一次。回调在主线程上同步运行
     *
     * 如果应用已经附加，则会立即执行回调
     *
     * @param packageName 监听的应用包名
     * @param listener 应用附加时执行的回调
     */
    fun registerAppAttachListener(packageName: String, listener: (Application) -> Unit) {
        val attached = attachedApplications[packageName]
        if (attached != null) {
            listener(attached)
            return
        }

        val listeners = appAttachListeners.getOrPut(packageName) { mutableSetOf() }
        synchronized(listeners) {
            listeners.add(listener)
        }
    }

    /**
     * 注销一个应用附加监听器
     *
     * 此操作会移除指定包名下的所有尚未触发的监听器
     *
     * @param packageName 取消监听的应用包名
     */
    fun unregisterAppAttachListeners(packageName: String) {
        appAttachListeners.remove(packageName)
    }
}