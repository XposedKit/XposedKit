package cc.meteormc.xposedkit.hook

import java.lang.reflect.Member

data class HookHandle(
    val member: Member,
    val type: HookType,
    val priority: Int,
    val callback: InvokeCallback,
    private val unhook: () -> Unit,
    private val replaceHook: (InvokeCallback) -> HookHandle,
) {
    @Volatile
    internal var isVaild = true

    fun unhook() {
        unhook.invoke()
        isVaild = false
    }

    @Synchronized
    fun replaceHook(callback: InvokeCallback): HookHandle {
        if (!isVaild) {
            throw IllegalStateException("This hook handle is no longer valid")
        }

        val newHandle = replaceHook.invoke(callback)
        isVaild = false
        return newHandle
    }
}
