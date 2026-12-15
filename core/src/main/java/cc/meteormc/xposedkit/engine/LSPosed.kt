package cc.meteormc.xposedkit.engine

import android.app.AppComponentFactory
import android.app.Application
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import cc.meteormc.xposedkit.XLog
import cc.meteormc.xposedkit.XposedKit
import cc.meteormc.xposedkit.hook.HookHandle
import cc.meteormc.xposedkit.hook.HookType
import cc.meteormc.xposedkit.hook.InvokeCallback
import cc.meteormc.xposedkit.hook.InvokeInfo
import cc.meteormc.xposedkit.nativelib.NativeBridge
import cc.meteormc.xposedkit.param.PackageLoadedParam
import cc.meteormc.xposedkit.param.ProcessLoadedParam
import cc.meteormc.xposedkit.param.ReloadingParam
import cc.meteormc.xposedkit.param.SystemServerStartingParam
import cc.meteormc.xposedkit.param.reload.ReloadInfo
import cc.meteormc.xposedkit.param.reload.ReloadSavedState
import cc.meteormc.xposedkit.util.ObjectExtras
import cc.meteormc.xposedkit.util.WeakDelegate
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.security.SecureRandom

/**
 * 面向 libxposed 的 XposedKit 引擎实现
 */
@RequiresApi(Build.VERSION_CODES.O)
class LSPosed : Engine, XposedModule() {
    private lateinit var processName: String

    @Volatile
    private var isReloading = false
    private val loadedPackages = mutableListOf<PackageSnapshot>()
    private var systemServerSnapshot: SystemServerSnapshot? = null
    private val oldHookHandles = mutableListOf<HookHandle>()

    companion object {
        private const val TAG = "LSPosedEngine"
    }

    override fun getModuleSource(): String {
        return moduleApplicationInfo.sourceDir
    }

    override fun getModuleAppInfo(): ApplicationInfo {
        return moduleApplicationInfo
    }

    override fun <T : Any> scanInstances(clazz: Class<T>, assignable: Boolean): List<T> {
//        if (apiVersion >= 103) {
//            return findInstances(clazz, assignable)
//        }

        if (NativeBridge.isAvailable) {
            return NativeBridge.VisitHeapObjects(clazz, assignable).toList()
        }

        return emptyList()
    }

    override fun deoptimize(member: Member): Boolean {
        if (member !is Executable) {
            throw IllegalArgumentException("Member must be an Executable in LSPosed framework")
        }

        return deoptimize(member)
    }

    override fun hook(
        member: Member,
        type: HookType,
        priority: Int,
        callback: InvokeCallback
    ): HookHandle {
        if (member !is Executable) {
            throw IllegalArgumentException("Member must be an Executable in LSPosed framework")
        }

        return executeHook(
            type,
            priority,
            callback,
            { member == it.member },
            { hook(member) }
        )
    }

    override fun hookClassInitializer(
        clazz: Class<*>,
        type: HookType,
        callback: InvokeCallback
    ): HookHandle {
        return executeHook(
            type,
            InvokeCallback.PRIORITY_NORMAL,
            callback,
            { it.member.name == "<clinit>" && it.member.declaringClass == clazz },
            { hookClassInitializer(clazz) }
        )
    }

    override fun invokeOriginal(member: Member, obj: Any?, vararg args: Any?): Any? {
        return member.toInvoker()
            .setType(XposedInterface.Invoker.Type.ORIGIN)
            .invoke(obj, *args)
    }

    override fun invokeSpecial(member: Member, obj: Any, vararg args: Any?): Any? {
        return member.toInvoker().invokeSpecial(obj, *args)
    }

    override fun getRemotePrefs(name: String): SharedPreferences {
        return getRemotePreferences(name)
    }

    override fun getRemoteFile(name: String): ParcelFileDescriptor {
        return openRemoteFile(name)
    }

    override fun getRemoteFiles(): List<String> {
        return listRemoteFiles().toList()
    }

    override fun printLog(
        log: XLog.LogRecord
    ) {
        if (log.exception != null) {
            log(log.priority, log.tag, log.message, log.exception)
        } else {
            log(log.priority, log.tag, log.message)
        }
    }

    @Keep
    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        XposedKit.init(this)
        XposedKit.prepare()

        processName = param.processName
        XLog.v(TAG, "Module loaded: processName=$processName")

        val processParam = ProcessLoadedParam(processName, param.isSystemServer, null)
        XposedKit.withModule { onProcessLoaded(processParam) }
    }

    @Keep
    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        val packageName = param.packageName
        val isFirstPackage = param.isFirstPackage
        XLog.v(TAG, "Package ready: packageName=${packageName}, isFirstPackage=${isFirstPackage}")

        val classLoader = param.classLoader
        val applicationInfo = param.applicationInfo
        val acf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) param.appComponentFactory else null
        val packageParam = PackageLoadedParam(
            processName,
            packageName,
            classLoader,
            applicationInfo,
            acf,
            isFirstPackage
        )
        XposedKit.withModule { onPackageLoaded(packageParam) }

        loadedPackages += PackageSnapshot(
            packageName,
            WeakReference(classLoader),
            applicationInfo,
            acf,
            isFirstPackage
        )
    }

    @Keep
    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        XLog.v(TAG, "System server starting")
        val systemParam = SystemServerStartingParam(param.classLoader)
        XposedKit.withModule { onSystemServerStarting(systemParam) }
        systemServerSnapshot = SystemServerSnapshot(
            WeakReference(param.classLoader)
        )
    }

    @Keep
    override fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean {
        XLog.v(TAG, "Hot reloading: extras=${param.extras}")
        if (isReloading) {
            XLog.w(TAG, "Hot reloading is already in progress, ignoring this request")
            return false
        }

        val reloadParam = ReloadingParam(
            processName,
            param.extras,
            ReloadSavedState()
        )
        if (!XposedKit.withModule { onReloading(reloadParam) }) {
            return false
        }

        val savedState = ReloadSavedState()
        savedState[InternalSavedStateKeys.USER_DATA] = reloadParam.savedState.asMap()
        savedState[InternalSavedStateKeys.LOADED_PACKAGES] = loadedPackages.mapNotNull { it.toState() }
        savedState[InternalSavedStateKeys.SYSTEM_SERVER_SNAPSHOT] = systemServerSnapshot?.toState()
        param.setSavedInstanceState(savedState.asMap())

        // 在此处完成清理操作
        loadedPackages.clear()
        ObjectExtras.cleanup()
        if (NativeBridge.isAvailable) {
            NativeBridge.Cleanup()
        }
        return true
    }

    @Keep
    @Suppress("UNCHECKED_CAST")
    override fun onHotReloaded(param: XposedModuleInterface.HotReloadedParam) {
        XposedKit.init(this)
        XLog.v(TAG, "Hot reloaded: extras=${param.extras}, processName=${param.processName}, isSystemServer=${param.isSystemServer}")

        isReloading = true
        processName = param.processName
        val extras = param.extras
        val savedState = ReloadSavedState.fromMap(param.savedInstanceState as Map<String, Any?>)

        oldHookHandles.clear()
        oldHookHandles += param.oldHookHandles.mapNotNull {
            val identifier = HookIdentifier.fromId(it.id) ?: return@mapNotNull null
            val callback = InvokeCallback {
                throw IllegalStateException("Old hook callback should not be invoked")
            }
            it.toHandle(
                identifier.type,
                identifier.priority,
                callback
            )
        }

        val oldHookSize = oldHookHandles.size
        XLog.v(TAG, "Found $oldHookSize old hook handles")

        XposedKit.prepare()
        XposedKit.withModule {
            val param = ProcessLoadedParam(
                processName,
                param.isSystemServer,
                ReloadInfo(
                    extras,
                    ReloadSavedState.fromMap(savedState[InternalSavedStateKeys.USER_DATA]),
                    oldHookHandles
                )
            )
            onProcessLoaded(param)
        }

        val systemServerSnapshot = savedState[InternalSavedStateKeys.SYSTEM_SERVER_SNAPSHOT]
        if (systemServerSnapshot != null) {
            XLog.v(TAG, "Loading new hooks for system server")
            val snapshot = SystemServerSnapshot.fromState(systemServerSnapshot)
            this.systemServerSnapshot = snapshot
            XposedKit.withModule {
                val param = SystemServerStartingParam(
                    snapshot.classLoader.get() ?: return@withModule
                )
                onSystemServerStarting(param)
            }
        }

        val packages = savedState[InternalSavedStateKeys.LOADED_PACKAGES]
        if (packages.isNotEmpty()) {
            XLog.v(TAG, "Loading new hooks for ${packages.size} packages")
            packages.forEach {
                val pkg = PackageSnapshot.fromState(it)
                loadedPackages += pkg
                XposedKit.withModule {
                    val param = PackageLoadedParam(
                        processName,
                        pkg.packageName,
                        pkg.classLoader.get() ?: return@withModule,
                        pkg.appInfo,
                        pkg.acf,
                        pkg.isFirstPackage
                    )
                    onPackageLoaded(param)
                }
                pkg.application?.let { app ->
                    XposedKit.onApplicationAttached(app)
                }
            }
        }

        isReloading = false
        if (oldHookHandles.isEmpty()) {
            XLog.v(TAG, "All old hook handles have been replaced")
            return
        }

        // 清除剩余的没有被替换的旧Hook
        XLog.v(TAG, "Replaced ${oldHookSize - oldHookHandles.size} old hook handles")
        oldHookHandles.forEach { it.unhook() }
        oldHookHandles.clear()
    }

    private fun Member.toInvoker(): XposedInterface.Invoker<*, out Executable> {
        return when (this) {
            is Method -> getInvoker(this)
            is Constructor<*> -> getInvoker(this)
            else -> {
                throw IllegalArgumentException("Member must be an Executable in LSPosed framework")
            }
        }
    }

    private fun XposedInterface.HookHandle.toHandle(
        type: HookType,
        priority: Int,
        callback: InvokeCallback
    ): HookHandle {
        return HookHandle(
            this.executable,
            type,
            priority,
            callback,
            { this.unhook() },
            {
                if (apiVersion < 102) {
                    throw UnsupportedOperationException("Replacing hook is not supported in the current API version")
                }

                val hooker = InterceptHooker(type, it)
                val handle = this@toHandle.replaceHook(hooker)
                handle.toHandle(
                    type,
                    priority,
                    it
                )
            }
        )
    }

    private inline fun executeHook(
        type: HookType,
        priority: Int,
        callback: InvokeCallback,
        filter: (HookHandle) -> Boolean,
        builder: () -> XposedInterface.HookBuilder
    ): HookHandle {
        if (isReloading) {
            synchronized(oldHookHandles) {
                val it = oldHookHandles.iterator()
                while (it.hasNext()) {
                    val element = it.next()
                    if (!element.isVaild) {
                        it.remove()
                        continue
                    }

                    if (type != element.type) continue
                    if (priority != element.priority) continue
                    if (filter(element)) {
                        it.remove()
                        return element.replaceHook(callback)
                    }
                }
            }
        }

        val hooker = InterceptHooker(type, callback)
        val identifier = HookIdentifier(type, priority)
        return builder()
            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .setPriority(priority)
            .run { if (apiVersion >= 102) setId(identifier.toId()) else this }
            .intercept(hooker)
            .toHandle(type, priority, callback)
    }

    private object InternalSavedStateKeys {
        val USER_DATA = ReloadSavedState.keyOf<Map<String, Any?>>("user_data")
        val LOADED_PACKAGES = ReloadSavedState.keyOf<List<Map<String, Any?>>>("loaded_packages")
        val SYSTEM_SERVER_SNAPSHOT = ReloadSavedState.keyOf<Map<String, Any?>?>("system_server_snapshot")
    }

    private data class SystemServerSnapshot(
        val classLoader: WeakReference<ClassLoader>
    ) {
        companion object {
            private val KEY_CLASS_LOADER = ReloadSavedState.keyOf<ClassLoader>("class_loader")

            fun fromState(state: Map<String, Any?>): SystemServerSnapshot {
                val state = ReloadSavedState.fromMap(state)
                return SystemServerSnapshot(
                    WeakReference(state[KEY_CLASS_LOADER])
                )
            }
        }

        fun toState(): Map<String, Any?>? {
            val currentLoader = classLoader.get() ?: return null
            val state = ReloadSavedState()
            state[KEY_CLASS_LOADER] = currentLoader
            return state.asMap()
        }
    }

    private data class PackageSnapshot(
        val packageName: String,
        val classLoader: WeakReference<ClassLoader>,
        val appInfo: ApplicationInfo,
        val acf: AppComponentFactory?,
        val isFirstPackage: Boolean
    ) {
        companion object {
            private val KEY_PACKAGE_NAME = ReloadSavedState.keyOf<String>("package_name")
            private val KEY_CLASS_LOADER = ReloadSavedState.keyOf<ClassLoader>("class_loader")
            private val KEY_APP_INFO = ReloadSavedState.keyOf<ApplicationInfo>("app_info")
            private val KEY_ACF = ReloadSavedState.keyOf<AppComponentFactory?>("acf")
            private val KEY_IS_FIRST_PACKAGE = ReloadSavedState.keyOf<Boolean>("is_first_package")
            private val KEY_APPLICATION = ReloadSavedState.keyOf<Application?>("application")

            fun fromState(state: Map<String, Any?>): PackageSnapshot {
                val state = ReloadSavedState.fromMap(state)
                return PackageSnapshot(
                    state[KEY_PACKAGE_NAME],
                    WeakReference(state[KEY_CLASS_LOADER]),
                    state[KEY_APP_INFO],
                    state[KEY_ACF],
                    state[KEY_IS_FIRST_PACKAGE]
                ).apply {
                    application = state[KEY_APPLICATION]
                }
            }
        }

        var application by WeakDelegate<Application>()

        fun toState(): Map<String, Any?>? {
            val currentLoader = classLoader.get() ?: return null
            val state = ReloadSavedState()
            state[KEY_PACKAGE_NAME] = packageName
            state[KEY_CLASS_LOADER] = currentLoader
            state[KEY_APP_INFO] = appInfo
            state[KEY_ACF] = acf
            state[KEY_IS_FIRST_PACKAGE] = isFirstPackage
            state[KEY_APPLICATION] = application
            return state.asMap()
        }
    }

    private data class HookIdentifier(
        val type: HookType,
        val priority: Int,
        val random: String = generateRandomString()
    ) {
        companion object {
            private val sr = SecureRandom()

            fun fromId(id: String?): HookIdentifier? {
                if (id.isNullOrBlank()) {
                    return null
                }

                val split = id.split(':')
                val type = runCatching { split.getOrNull(0)?.let { HookType.valueOf(it) } }.getOrNull() ?: return null
                val priority = split.getOrNull(1)?.toIntOrNull() ?: return null
                val random = split.getOrNull(2).orEmpty().ifBlank { generateRandomString() }
                return HookIdentifier(type, priority, random)
            }

            private fun generateRandomString(): String {
                val bytes = ByteArray(16)
                sr.nextBytes(bytes)
                return bytes.joinToString("") { "%02x".format(it) }
            }
        }

        fun toId(): String {
            return "${type.name}:$priority:$random"
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is HookIdentifier) return false

            if (type != other.type) return false
            if (priority != other.priority) return false

            return true
        }

        override fun hashCode(): Int {
            var result = 1
            result = 31 * result + type.ordinal
            result = 31 * result + priority
            return result
        }
    }

    private class InterceptHooker(
        private val type: HookType,
        private val callback: InvokeCallback
    ) : XposedInterface.Hooker {
        @Keep
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val member: Member = chain.executable
            return when (this.type) {
                HookType.BEFORE -> {
                    val args = chain.args.toTypedArray()
                    val info = InvokeInfo(
                        member,
                        chain.thisObject,
                        args,
                        null,
                        null
                    )
                    callback(info)
                    if (info.cancelled) {
                        info.result
                    } else {
                        chain.proceed(args)
                    }
                }
                HookType.AFTER -> {
                    val result = chain.runCatching { proceed() }
                    val info = InvokeInfo(
                        member,
                        chain.thisObject,
                        chain.args.toTypedArray(),
                        result.getOrNull(),
                        result.exceptionOrNull()
                    )
                    callback(info)
                    if (info.exception != null) {
                        throw info.exception
                    }

                    info.result
                }
            }
        }
    }
}