package cc.meteormc.xposedkit.param.reload

import android.os.Bundle
import cc.meteormc.xposedkit.hook.HookHandle

/**
 * 模块重载后在进程回调中收到的恢复数据
 *
 * @property extras 触发重载时传递给模块的额外数据
 * @property savedState 重载前写入的状态容器
 */
data class ReloadInfo(
    val extras: Bundle?,
    val savedState: ReloadSavedState,
    val oldHookHandles: List<HookHandle>
)