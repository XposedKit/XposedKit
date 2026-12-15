package cc.meteormc.xposedkit.support

import android.app.Activity
import android.app.ActivityThread
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PersistableBundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import cc.meteormc.xposedkit.XLog
import cc.meteormc.xposedkit.XposedKit
import cc.meteormc.xposedkit.call
import cc.meteormc.xposedkit.get
import cc.meteormc.xposedkit.put
import cc.meteormc.xposedkit.reflect

/**
 * 为模块提供独立的 [Context] 包装，使模块能够在宿主进程中
 * 使用自身的资源、主题、包信息和类加载器等，同时复用宿主环境的系统服务能力
 *
 * **注意：** 此功能可能存在兼容性问题或其他不稳定行为，
 * 如果遇到问题，请提交 [Issue](https://github.com/XposedKit/XposedKit/issues)
 *
 * 使用示例：
 *
 * ```kotlin
 * XposedKit.registerAppAttachListener(packageName) {
 *     val moduleContext = ModuleContextWrapper(it)
 *     // 正常使用宿主的系统服务能力
 *     moduleContext.packageManager.getLaunchIntentForPackage(packageName)
 *     // 可以直接读取模块资源
 *     moduleContext.getString(R.string.the_module_resource)
 *     // 允许直接启动模块中声明的Activity
 *     moduleContext.startActivity(
 *         Intent(moduleContext, ModuleActivity::class.java)
 *     )
 * }
 * ```
 *
 * @param base 用于包装的基础 [Context]
 * @param mResources 指向模块的 [Resources]
 * @param mThemeId 模块的默认主题，无可用主题时继承上级
 */
open class ModuleContextWrapper(
    base: Context,
    val mResources: Resources = XposedKit.createModuleResources(
        base.resources.displayMetrics,
        base.resources.configuration,
        base.resources.assets
    ),
    val mThemeId: Int = XposedKit.moduleAppInfo.theme
) : ContextWrapper(base) {
    companion object {
        private const val TAG = "ModuleContextWrapper"

        private const val MAX_LOADER_NAME = 20

        val ContextWrapper.hostContext: Context?
            get() {
                if (this is ModuleContextWrapper) {
                    return baseContext
                }

                return findContextImpl(this)
            }

        private val sImplClass by lazy {
            "android.app.ContextImpl".reflect(Context::class.java.classLoader!!) {
                type
            }
        }

        private fun findContextImpl(wrapper: Context): Context? {
            var contextImpl = wrapper
            while (contextImpl is ContextWrapper) {
                contextImpl = contextImpl.baseContext
            }

            return contextImpl.takeIf { sImplClass?.isInstance(it) == true }
        }
    }

    private var mImpl: Context? = null
    private var mThread: ActivityThread? = null
    private var mProxyActivity: ComponentName? = null
    private val mInflater by lazy {
        LayoutInflater.from(baseContext).cloneInContext(this)
    }
    private val mTheme by lazy {
        resources.newTheme()
    }

    init {
        findContextImpl(base)?.let {
            this.mImpl = it
            this.mThread = sImplClass?.reflect {
                field("mMainThread")?.get(it) as? ActivityThread?
            }
        }
    }

    override fun getAssets(): AssetManager {
        return mResources.assets
    }

    override fun getResources(): Resources {
        return mResources
    }

    override fun getApplicationContext(): Context {
        return baseContext
    }

    override fun setTheme(resid: Int) {

    }

    override fun getTheme(): Resources.Theme {
        if (mThemeId <= 0) return super.theme
        mTheme.applyStyle(mThemeId, true)
        return mTheme
    }

    override fun getClassLoader(): ClassLoader {
        return XposedKit.engine.javaClass.classLoader!!
    }

    override fun getPackageName(): String {
        return XposedKit.modulePackageName
    }

    override fun getPackageResourcePath(): String? {
        return XposedKit.moduleSource
    }

    override fun getPackageCodePath(): String? {
        return XposedKit.moduleSource
    }

    override fun getSystemService(name: String): Any? {
        if (name == LAYOUT_INFLATER_SERVICE) {
            return mInflater
        }

        return super.getSystemService(name)
    }

    override fun startActivity(intent: Intent) {
        startActivity(intent, null)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        XLog.d(TAG, "startActivity: ${intent.component}")
        val targetActivityInfo = XposedKit.modulePackageInfo.activities?.firstOrNull {
            intent.component == ComponentName(it.packageName, it.name)
        }

        if (targetActivityInfo == null) {
            XLog.d(TAG, "startActivity: target activity not found, fallback to default implementation")
            super.startActivity(intent, options)
            return
        }

        val pm = baseContext.packageManager
        val basePackage = baseContext.packageName
        if (mProxyActivity == null) {
            val runningActivities by lazy {
                ActivityThread::class.reflect {
                    val records = field("mActivities")?.get<Map<*, ActivityThread.ActivityClientRecord>>(mThread)
                        ?.values
                        ?: return@reflect null
                    ActivityThread.ActivityClientRecord::class.reflect {
                        records.filter {
                            field("paused")?.get<Boolean>(it) == false
                        }.mapNotNull {
                            field("activity")?.get<Activity>(it)?.javaClass?.name
                        }
                    }
                } ?: emptyList()
            }
            val pendingActivities = pm.getPackageInfo(basePackage, PackageManager.GET_ACTIVITIES)
                .activities!!
                .filter {
                    // 过滤activity-alias
                    if (it.targetActivity != null) return@filter false
                    // 过滤launchMode与targetInfo不一致的Activity
                    if (it.launchMode != targetActivityInfo.launchMode) return@filter false
                    // 非standard模式下过滤已经在运行的Activity
                    if (it.launchMode != ActivityInfo.LAUNCH_MULTIPLE && it.name in runningActivities) return@filter false
                    return@filter true
                }
                .ifEmpty {
                    throw IllegalStateException(
                        "No valid Activity found in '$basePackage'! Use ModuleContextWrapper#setProxyActivity to fix this issue"
                    )
                }
            XLog.d(TAG, "Found ${pendingActivities.size} valid activities for ${targetActivityInfo.name}}")

            val info = pendingActivities.first()
            mProxyActivity = ComponentName(info.packageName, info.name)
            XLog.d(TAG, "startActivity: proxy activity is ${mProxyActivity?.className}, real activity is ${intent.component?.className}")
        }

        val newIntent = Intent()
        newIntent.flags = intent.flags
        newIntent.putExtra("is_proxy_activity", true)
        newIntent.putExtra("intent_wrapper", intent)
        newIntent.putExtra("target_activity_info", targetActivityInfo)
        newIntent.setComponent(mProxyActivity)

        val activityThread = mThread!!
        var instrumentation = activityThread.instrumentation
        if (instrumentation !is ProxyInstrumentation) {
            instrumentation = ProxyInstrumentation(instrumentation)
            ActivityThread::class.reflect {
                field("mInstrumentation")?.apply {
                    put(activityThread, instrumentation)
                    XLog.d(TAG, "startActivity: instrumentation replaced ${this[activityThread].javaClass}")
                }
            }
        }

        XLog.d(TAG, "startActivity: calling execStartActivity with component ${newIntent.component}")
        val result = Instrumentation::class.reflect {
            method(
                "execStartActivity",
                Context::class.java,
                IBinder::class.java,
                IBinder::class.java,
                Activity::class.java,
                Intent::class.java,
                Int::class.javaPrimitiveType!!,
                Bundle::class.java
            )!!
        }.call<Instrumentation.ActivityResult?>(
            instrumentation,
            this,
            activityThread.applicationThread,
            null,
            null,
            newIntent,
            -1,
            options
        ) ?: return
        XLog.d(TAG, "startActivity: execStartActivity result code=${result.resultCode}, data=${result.resultData}")
    }

    override fun startActivities(intents: Array<Intent>) {
        startActivities(intents, null)
    }

    override fun startActivities(intents: Array<Intent>, options: Bundle?) {
        throw UnsupportedOperationException("startActivities is not supported in ModuleContextWrapper")
    }

    /**
     * 设置用于启动模块 [Activity] 的代理 Activity
     *
     * ### 原理
     *
     * 了解它的作用之前，首先需要了解 [startActivity] 的工作原理。
     * 由于 Android 不支持在宿主进程中直接原地启动其它 Apk 中的 Activity，
     * 所以可以通过先启动一个代理 Activity，使系统服务同意启动目标 Activity。
     * 然后在代理 Activity 的实例化阶段，将它替换为真正的模块 Activity
     *
     * ### 如何使用
     *
     * 大多数情况下，内置的 Activity 过滤已经能够满足需求。
     * 当发现模块 Activity 无法启动时，应当优先检查详细日志输出的
     * 代理 Activity 能否正常拉起。如果不符合要求，可以尝试更换。
     * 选择代理 Activity 的依据是：
     *
     * 1. 必须在宿主应用中定义
     * 2. 必须能够正常启动
     * 3. 如果 `launchMode` 不为 `standard`，需要选择不常用的 Activity，否则可能直接复用现有实例
     * 4. 启动时不会造成其它副作用（通常无需考虑）
     *
     * @param component 目标代理的 [ComponentName]
     */
    fun setProxyActivity(component: ComponentName) {
        mProxyActivity = component
    }

    @Suppress("DEPRECATION")
    private inner class ProxyInstrumentation(base: Instrumentation) : InstrumentationWrapper(base) {
        override fun callActivityOnCreate(activity: Activity?, icicle: Bundle?) {
            prepareActivity(activity, icicle)
            super.callActivityOnCreate(activity, icicle)
        }

        override fun callActivityOnCreate(activity: Activity?, icicle: Bundle?, persistentState: PersistableBundle?) {
            prepareActivity(activity, icicle)
            super.callActivityOnCreate(activity, icicle, persistentState)
        }

        override fun newActivity(
            cl: ClassLoader?,
            className: String?,
            intent: Intent?
        ): Activity? {
            return tryNewModuleActivity(intent) ?: super.newActivity(cl, className, intent)
        }

        override fun newActivity(
            clazz: Class<*>?,
            context: Context?,
            token: IBinder?,
            application: Application?,
            intent: Intent?,
            info: ActivityInfo?,
            title: CharSequence?,
            parent: Activity?,
            id: String?,
            lastNonConfigurationInstance: Any?
        ): Activity? {
            return tryNewModuleActivity(intent) ?: super.newActivity(
                clazz,
                context,
                token,
                application,
                intent,
                info,
                title,
                parent,
                id,
                lastNonConfigurationInstance
            )
        }

        override fun onException(obj: Any?, e: Throwable?): Boolean {
            if (obj !is Activity) return super.onException(obj, e)

            val intent = obj.intent.copy()
            val component = intent.component ?: return false
            if (!this.isProxyActivity(intent) && packageName != component.packageName) {
                return super.onException(obj, e)
            }

            XLog.e(
                TAG,
                "Unable to start activity '${this.getRealIntent(intent)?.component ?: component}'" +
                        " from module '${packageName}'" +
                        " in package '${baseContext.packageName}'",
                e
            )
            return true
        }

        private fun prepareActivity(activity: Activity?, icicle: Bundle?) {
            if (activity == null) return

            val intent = activity.intent.copy()
            if (!this.isProxyActivity(intent)) return
            XLog.d(TAG, "prepareActivity: preparing activity ${activity.javaClass.name} for module context")

            icicle?.classLoader = classLoader

            activity.intent = this.getRealIntent(intent)?.apply {
                setExtrasClassLoader(classLoader)
            } ?: intent
            ContextThemeWrapper::class.reflect {
                field("mBase")?.put(activity, this@ModuleContextWrapper)
                field("mResources")?.put(activity, mResources)
            }

            // 配置Activity的主题 如果没有可用主题则使用默认主题 (一般取决于宿主)
            val targetActivityInfo = this.getTargetActivityInfo(intent)
            val themeId = targetActivityInfo?.theme ?: 0
            // 优先使用模块自定义的主题
            if (themeId != 0) {
                activity.setTheme(themeId)
            } else if (mThemeId > 0) {
                // 其次跟随ModuleContextWrapper设置的主题
                activity.setTheme(mThemeId)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    activity.theme = theme
                } else {
                    ContextThemeWrapper::class.reflect {
                        field("mTheme")?.put(activity, theme)
                    }
                }
            }
        }

        private fun tryNewModuleActivity(intent: Intent?): Activity? {
            if (intent == null) return null

            val intent = intent.copy()
            if (!this.isProxyActivity(intent)) return null
            XLog.d(TAG, "tryNewModuleActivity: current component is ${intent.component}")

            val realIntent = this.getRealIntent(intent) ?: return null
            val realComponent = realIntent.component ?: return null
            XLog.d(TAG, "tryNewModuleActivity: real component is $realComponent")

            val activityInfo = this.getTargetActivityInfo(intent)
            val className = activityInfo?.targetActivity ?: activityInfo?.name ?: realComponent.className
            return try {
                var loaderName = classLoader.toString()
                if (loaderName.length > MAX_LOADER_NAME) {
                    loaderName = loaderName.take(MAX_LOADER_NAME) + "..."
                }

                XLog.d(TAG, "tryNewModuleActivity: trying use classloader '$loaderName' to load activity '$className'")
                super.newActivity(
                    classLoader,
                    className,
                    realIntent
                )
            } catch (e: ClassNotFoundException) {
                XLog.e(
                    TAG,
                    "Failed to find Activity '$className'" +
                            " from module '${packageName}'" +
                            " in package '${baseContext.packageName}'",
                    e
                )
                null
            }
        }

        // 由于读取操作会导致提前解析
        // 此处拷贝以避免修改原始Intent
        // 否则会出现ClassLoader冲突
        private fun Intent.copy() = Intent(this)

        private fun isProxyActivity(intent: Intent): Boolean {
            return intent.getBooleanExtra("is_proxy_activity", false)
        }

        private fun getRealIntent(intent: Intent): Intent? {
            return intent.getParcelableExtra("intent_wrapper")
        }

        private fun getTargetActivityInfo(intent: Intent): ActivityInfo? {
            return intent.getParcelableExtra("target_activity_info")
        }
    }
}