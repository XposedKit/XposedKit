package cc.meteormc.xposedkit.param.reload

import android.os.Bundle
import cc.meteormc.xposedkit.hook.HookHandle

data class ReloadInfo(
    val extras: Bundle?,
    val savedState: ReloadSavedState,
    val oldHookHandles: List<HookHandle>
)