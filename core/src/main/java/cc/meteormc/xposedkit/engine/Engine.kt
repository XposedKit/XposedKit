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
import java.lang.reflect.Member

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

    /**
     * @see [cc.meteormc.xposedkit.deoptimize]
     */
    fun deoptimize(member: Member): Boolean

    /**
     * 在指定成员前后注册调用回调，并返回可撤销的句柄
     */
    fun hook(
        member: Member,
        type: HookType,
        priority: Int,
        callback: InvokeCallback
    ): HookHandle

    /**
     * 注册指定类的静态初始化器回调
     */
    fun hookClassInitializer(
        clazz: Class<*>,
        type: HookType,
        callback: InvokeCallback
    ): HookHandle

    /**
     * 绕过当前钩子调用目标成员的原始实现
     */
    fun invokeOriginal(member: Member, obj: Any?, vararg args: Any?): Any?

    /**
     * 以非虚方式调用成员实现，通常用于调用父类实现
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