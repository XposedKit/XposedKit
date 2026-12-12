package cc.meteormc.xposedkit.hook

import java.lang.reflect.Member

data class HookHandle(
    val member: Member,
    val type: HookType,
    val priority: Int,
    val callback: InvokeCallback,
    private val unhook: () -> Unit,
    private val replace: (InvokeCallback) -> HookHandle?,
) {
    @Volatile
    internal var isVaild = true

    fun unhook() {
        unhook.invoke()
        isVaild = false
    }

    @Synchronized
    fun replace(callback: InvokeCallback): HookHandle? {
        if (!isVaild) return null
        val newHandle = replace.invoke(callback)
        if (newHandle != null) {
            isVaild = false
        }

        return newHandle
    }
}
