package cc.meteormc.xposedkit.param

import android.os.Bundle
import cc.meteormc.xposedkit.param.reload.ReloadSavedState

/**
 * 承载模块重载时的信息
 *
 * @property processName 当前进程名
 * @property extras 触发重载时传递给模块的额外数据
 * @property savedState 供模块写入跨重载状态的容器
 */
data class ReloadingParam(
    val processName: String,
    val extras: Bundle?,
    val savedState: ReloadSavedState
)