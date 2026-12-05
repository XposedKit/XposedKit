package cc.meteormc.xposedkit.param

import cc.meteormc.xposedkit.param.reload.ReloadInfo

data class ProcessLoadedParam(
    val processName: String,
    val isSystemServer: Boolean,
    val reloadInfo: ReloadInfo?
) {
    val isReloading: Boolean
        get() = reloadInfo != null
}
