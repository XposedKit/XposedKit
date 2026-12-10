package cc.meteormc.xposedkit.util

import cc.meteormc.xposedkit.XLog
import java.lang.reflect.Method

object StackAnalyzer {
    private const val TAG = "StackAnalyzer"

    val stackTrace: Iterable<StackTraceElement>
        get() {
            return Thread.currentThread()
                .stackTrace
                .asSequence()
                // 删除以下两条堆栈:
                // dalvik.system.VMStack.getThreadStackTrace
                // java.lang.Thread.getStackTrace
                .drop(2)
                // 删除当前StackAnalyzer类自身的堆栈
                .dropWhile { it.className == this.javaClass.name }
                // 过滤编译器生成的无用方法
                .filter {
                    val className = it.className
                    val methodName = it.methodName
                    val sourceName = it.fileName.orEmpty()
                    if (className.startsWith($$$"-$$Nest")) return@filter false
                    if (className.contains($$$"$$ExternalSynthetic")) return@filter false
                    if (methodName.startsWith("access$")) return@filter false
                    if (sourceName.contentEquals($$$"D8$$SyntheticClass")) return@filter false
                    return@filter true
                }
                .asIterable()
        }

    val caller: StackTraceElement?
        get() = stackTrace.elementAtOrNull(1)

    val callerClass: String?
        get() = caller?.className

    val callerMethod: String?
        get() = caller?.methodName

    fun dumpStack() {
        XLog.d(TAG, stackTrace.joinToString("\n", "Stack trace:\n") { "\tat $it" })
    }

    fun isCalledFrom(fullName: String): Boolean {
        val normalized = fullName.replace('#', '.')
        return stackTrace.any { normalized == "${it.className}.${it.methodName}" }
    }

    fun isCalledFrom(clazz: Class<*>): Boolean {
        return isCalledFrom(className = clazz.name)
    }

    fun isCalledFrom(method: Method): Boolean {
        return isCalledFrom(className = method.declaringClass.name, methodName = method.name)
    }

    fun isCalledFrom(className: String? = null, methodName: String? = null): Boolean {
        if (className == null && methodName == null) {
            return false
        }

        return stackTrace.any {
            if (className != null && className != it.className) return@any false
            if (methodName != null && methodName != it.methodName) return@any false
            true
        }
    }
}