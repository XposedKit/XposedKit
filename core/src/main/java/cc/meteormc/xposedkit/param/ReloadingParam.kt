package cc.meteormc.xposedkit.param

import android.os.Bundle

data class ReloadingParam(
    val processName: String,
    val extras: Bundle?,
    var savedData: Any?
)