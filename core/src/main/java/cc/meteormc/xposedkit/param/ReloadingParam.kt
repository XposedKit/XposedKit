package cc.meteormc.xposedkit.param

import android.os.Bundle
import cc.meteormc.xposedkit.param.reload.ReloadSavedState

data class ReloadingParam(
    val processName: String,
    val extras: Bundle?,
    var savedState: ReloadSavedState?
)