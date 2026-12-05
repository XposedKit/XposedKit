package cc.meteormc.xposedkit.param

import android.os.Bundle

data class ProcessLoadedParam(
    val processName: String,
    val isSystemServer: Boolean,
    val reloadInfo: ReloadInfo? = null
) {
    val isReloading: Boolean
        get() = reloadInfo != null

    data class ReloadInfo(
        val extras: Bundle?,
        var savedData: Any?
    ) {
        fun <T> savedData(): T {
            @Suppress("UNCHECKED_CAST")
            return savedData as T
        }
    }
}
