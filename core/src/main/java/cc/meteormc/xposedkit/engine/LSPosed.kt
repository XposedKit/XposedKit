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
import cc.meteormc.xposedkit.util.AtomicBooleanDelegate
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

@RequiresApi(Build.VERSION_CODES.O)
class LSPosed : Engine, XposedModule() {
    private lateinit var processName: String
    private var isReloading by AtomicBooleanDelegate(false)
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

        var handle: HookHandle? = null
        val identifier = HookIdentifier(type, priority)
        if (isReloading) {
            handle = replaceHook(callback) {
                if (member != it.member) return@replaceHook false
                if (type != it.type) return@replaceHook false
                if (priority != it.priority) return@replaceHook false
                true
            }
        }

        if (handle == null) {
            handle = hook(member)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .setPriority(identifier.priority)
                .run { if (apiVersion >= 102) setId(identifier.toId()) else this }
                .intercept(InterceptHooker(type, callback))
                .toHandle(type, priority, callback)
        }

        return handle
    }

    override fun hookClassInitializer(
        clazz: Class<*>,
        type: HookType,
        callback: InvokeCallback
    ): HookHandle {
        var handle: HookHandle? = null
        if (isReloading) {
            handle = replaceHook(callback) {
                val member = it.member
                member.name == "<clinit>" && member.declaringClass == clazz
            }
        }

        if (handle == null) {
            handle = hookClassInitializer(clazz)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(InterceptHooker(type, callback))
                .toHandle(
                    type,
                    InvokeCallback.PRIORITY_NORMAL,
                    callback,
                )
        }

        return handle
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

        processName = param.processName
        val extras = param.extras
        val savedState = ReloadSavedState.fromMap(param.savedInstanceState as Map<String, Any?>)
        val oldHookHandles = param.oldHookHandles.mapNotNull {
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
        XLog.v(TAG, "Found $oldHookSize old hook handles from previous module code")

        isReloading = true
        this.oldHookHandles.clear()
        this.oldHookHandles.addAll(oldHookHandles)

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
        }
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

        isReloading = false
        this.oldHookHandles.apply {
            XLog.v(TAG, "Replaced ${oldHookSize - size} old hook handles")
            if (isEmpty()) {
                XLog.v(TAG, "All old hook handles have been replaced")
                return@apply
            }

            XLog.v(TAG, "$size old hook handles remain that were not replaced")
            // 清除剩余的没有被替换的旧Hook
            forEach { it.unhook() }
            clear()
        }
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

    private fun replaceHook(callback: InvokeCallback, predicate: (HookHandle) -> Boolean): HookHandle? {
        // 当热重载时 如果存在与之前相同参数的HookHandle
        // 则可以认为它们是同一个钩子（哪怕实际上可能不是同一个）
        // 所以可以直接替换
        synchronized(oldHookHandles) {
            val iterator = oldHookHandles.iterator()
            while (iterator.hasNext()) {
                val handle = iterator.next()
                if (!handle.isVaild) {
                    iterator.remove()
                    continue
                }

                if (predicate(handle)) {
                    // 如果找到了之前的HookHandle 则替换为新的Hooker
                    iterator.remove()
                    return handle.replace(callback)
                }
            }
        }

        // 如果没找到 说明可能是新的hook
        return null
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