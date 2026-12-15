package cc.meteormc.xposedkit.engine

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.ParcelFileDescriptor
import cc.meteormc.xposedkit.XLog
import cc.meteormc.xposedkit.XposedKit
import cc.meteormc.xposedkit.hook.HookHandle
import cc.meteormc.xposedkit.hook.HookType
import cc.meteormc.xposedkit.hook.InvokeCallback
import cc.meteormc.xposedkit.provider.RemoteFileProvider
import cc.meteormc.xposedkit.provider.RemotePreferencesProvider
import java.lang.reflect.Constructor
import java.lang.reflect.Member
import java.lang.reflect.Method

/**
 * XposedKit 与 Xposed 框架之间的适配接口
 */
internal interface Engine {
    /**
     * @see [XposedKit.apiVersion]
     */
    fun getApiVersion(): Int

    /**
     * @see [XposedKit.frameworkName]
     */
    fun getFrameworkName(): String

    /**
     * @see [XposedKit.frameworkVersion]
     */
    fun getFrameworkVersion(): String

    /**
     * @see [XposedKit.frameworkVersionCode]
     */
    fun getFrameworkVersionCode(): Long

    /**
     * @see [XposedKit.frameworkProperties]
     */
    fun getFrameworkProperties(): Long

    /**
     * @see [XposedKit.moduleSource]
     */
    fun getModuleSource(): String

    /**
     * @see [XposedKit.moduleAppInfo]
     */
    fun getModuleAppInfo(): ApplicationInfo

    fun <T : Any> scanInstances(clazz: Class<T>, assignable: Boolean): List<T>

    /**
     * @see [cc.meteormc.xposedkit.deoptimize]
     */
    fun deoptimize(member: Member): Boolean

    /**
     * Hook a [Method] / [Constructor]
     *
     * @param member the target to be hooked
     * @param type the type of the hook
     * @param priority the priority of the hook
     * @param callback the callback for the hook
     * @return the handle for the hook
     *
     * @see InvokeCallback
     */
    fun hook(
        member: Member,
        type: HookType,
        priority: Int,
        callback: InvokeCallback
    ): HookHandle

    /**
     * Hook the static initializer (`<clinit>`) of a class
     *
     * @param clazz the class whose static initializer is to be hooked
     * @param type the type of the hook
     * @param callback the callback for the hook
     * @return the handle for the hook
     *
     * @see InvokeCallback
     */
    fun hookClassInitializer(
        clazz: Class<*>,
        type: HookType,
        callback: InvokeCallback
    ): HookHandle

    /**
     * Invokes the original executable.
     *
     * @param member the target to be invoked
     * @param obj the instance
     * @param args the arguments for the call
     * @return the result of the invocation
     */
    fun invokeOriginal(member: Member, obj: Any?, vararg args: Any?): Any?

    /**
     * Invokes the special (non-virtual) executable.
     *
     * Its functionality is equivalent to JNI's `CallNonvirtualXxxMethod`
     *
     * @param member the target to be invoked
     * @param obj the instance
     * @param args the arguments for the call
     * @return the result of the invocation
     */
    fun invokeSpecial(member: Member, obj: Any, vararg args: Any?): Any?

    /**
     * @see [RemotePreferencesProvider.get]
     */
    fun getRemotePrefs(name: String): SharedPreferences

    /**
     * @see [RemoteFileProvider.get]
     */
    fun getRemoteFile(name: String): ParcelFileDescriptor

    /**
     * @see [RemoteFileProvider.files]
     */
    fun getRemoteFiles(): List<String>

    /**
     * 打印一条消息到 Xposed 日志
     */
    fun printLog(log: XLog.LogRecord)
}