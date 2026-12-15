package cc.meteormc.xposedkit.param

import cc.meteormc.xposedkit.param.reload.ReloadInfo

/**
 * 承载当前进程加载时的信息
 *
 * @property processName 当前进程名
 * @property isSystemServer 当前进程是否为 system_server
 * @property reloadInfo 重载参数和信息
 */
data class ProcessLoadedParam(
    val processName: String,
    val isSystemServer: Boolean,
    val reloadInfo: ReloadInfo?
) {
    /** 模块是否通过重载进入此进程 */
    val isReloading: Boolean
        get() = reloadInfo != null
}
