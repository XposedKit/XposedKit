package cc.meteormc.xposedkit.param.reload

import android.os.Bundle

data class ReloadInfo(
    val extras: Bundle?,
    var savedState: ReloadSavedState
)