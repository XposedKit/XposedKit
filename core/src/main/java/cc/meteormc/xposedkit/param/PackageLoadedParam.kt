package cc.meteormc.xposedkit.param

import android.app.AppComponentFactory
import android.content.pm.ApplicationInfo

/**
 * 承载目标包加载时的信息
 *
 * @property processName 当前进程名
 * @property packageName 当前包名
 * @property classLoader 当前包使用的 [ClassLoader]
 * @property appInfo 当前包的 [ApplicationInfo]
 * @property componentFactory 当前包的 [AppComponentFactory]
 * @property isFirstPackage 当前包是否是本进程中加载的第一个包
 * @property isSystemServer 当前进程是否为 system_server
 */
data class PackageLoadedParam(
    val processName: String,
    val packageName: String,
    val classLoader: ClassLoader,
    val appInfo: ApplicationInfo,
    val componentFactory: AppComponentFactory?,
    val isFirstPackage: Boolean
)
