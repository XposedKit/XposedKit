package cc.meteormc.xposedkit.hook

import cc.meteormc.xposedkit.util.AtomicBooleanDelegate
import java.lang.reflect.Member

data class HookHandle(
    val member: Member,
    val type: HookType,
    val priority: Int,
    val callback: InvokeCallback,
    private val unhook: () -> Unit,
    private val replace: (InvokeCallback) -> HookHandle?,
) {
    var isVaild by AtomicBooleanDelegate(true)

    fun unhook() {
        unhook.invoke()
        isVaild = false
    }

    fun replace(callback: InvokeCallback): HookHandle? {
        if (!isVaild) return null
        val newHandle = replace.invoke(callback)
        if (newHandle != null) {
            isVaild = false
        }

        return newHandle
    }
}
