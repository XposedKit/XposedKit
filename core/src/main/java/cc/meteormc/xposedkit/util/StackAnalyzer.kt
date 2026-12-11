package cc.meteormc.xposedkit.util

import cc.meteormc.xposedkit.XLog
import java.lang.reflect.Method

/**
 * 当前线程的调用堆栈分析工具，用于获取、解析和分析当前线程的调用堆栈，
 * 提供调用者信息提取、调用来源判断以及堆栈打印等功能
 *
 * 与直接调用 [Thread.getStackTrace] 不同，本工具会对原始堆栈进行预处理，
 * 移除运行时内部的堆栈采集入口、工具类自身的调用帧，以及部分编译器生成的合成方法，
 * 从而尽可能得到更接近实际业务调用关系的堆栈信息
 *
 * 需要注意的是，由于调用帧不包含参数列表、返回类型等信息，
 * 所以此方式仅作为参考，不推荐作为稳定的信息来源或唯一判断依据
 *
 * @see StackTraceElement
 * @see Thread.getStackTrace
 */
object StackAnalyzer {
    private const val TAG = "StackAnalyzer"

    /**
     * 获取当前线程的调用堆栈
     *
     * ### 堆栈处理规则
     *
     * 1. **跳过堆栈顶部的两个运行时内部调用帧**
     *    - `dalvik.system.VMStack.getThreadStackTrace`
     *    - `java.lang.Thread.getStackTrace`
     *
     * 2. **移除连续位于堆栈顶部的 [StackAnalyzer] 自身调用帧**
     *
     * 3. **过滤编译器生成的合成调用帧**
     *    - 类名以 `-$$Nest` 开头的调用帧
     *    - 类名包含 `$$ExternalSynthetic` 的调用帧
     *    - 方法名以 `access$` 开头的调用帧
     *    - 源文件名为 `D8$$SyntheticClass` 的调用帧
     *
     *    这些成员通常由编译器或 Android 工具链生成，
     *    并不直接对应实际的业务代码
     *
     * @return 一个惰性 [Iterable]，表示处理后的调用堆栈
     */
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

    /**
     * 获取当前调用者的直接上层调用方 (Caller of Caller)
     *
     * ```text
     * caller()
     *   └── function()
     *         └── StackAnalyzer.caller
     * ```
     *
     * @return 调用当前函数的调用方对应的 [StackTraceElement]
     *
     * @see callerClass
     * @see callerMethod
     */
    val caller: StackTraceElement?
        get() = stackTrace.elementAtOrNull(1)

    /**
     * 获取当前调用者的直接上层调用方所属类
     *
     * @return 调用当前函数的调用方所属类
     *
     * @see caller
     * @see StackTraceElement.className
     */
    val callerClass: String?
        get() = caller?.className

    /**
     * 获取当前调用者的直接上层调用方的方法名
     *
     * @return 调用当前函数的调用方的方法名
     *
     * @see caller
     * @see StackTraceElement.methodName
     */
    val callerMethod: String?
        get() = caller?.methodName

    /**
     * 打印当前线程的调用堆栈到日志
     *
     * 以 Debug 级别输出日志，具体行为由 [XLog] 决定
     *
     * 输出格式示例：
     *
     * ```text
     * Stack trace:
     *     at com.example.Repository.loadData(Repository.kt)
     *     at com.example.MainApplication.onCreate(MainActivity.kt)
     *     at android.app.Instrumentation.callApplicationOnCreate(Instrumentation.java)
     *     at android.app.ActivityThread.handleBindApplication(ActivityThread.java)
     *     at android.app.ActivityThread$H.handleMessage(ActivityThread.java)
     *     at android.os.Handler.dispatchMessage(Handler.java)
     *     at android.os.Looper.loopOnce(Looper.java)
     *     at android.os.Looper.loop(Looper.java)
     *     at android.os.HandlerThread.run(HandlerThread.java:67)
     * ```
     *
     * @see XLog.d
     */
    fun dumpStack() {
        XLog.d(TAG, stackTrace.joinToString("\n", "Stack trace:\n") { "\tat $it" })
    }

    /**
     * 判断当前调用链中是否存在指定的完整方法标识
     *
     * 使用示例：
     *
     * ```kotlin
     * isCalledFrom("com.example.MainApplication.onCreate")
     *
     * isCalledFrom("android.app.Instrumentation#callApplicationOnCreate")
     * ```
     *
     * @param fullName 完整方法标识
     * @return 当前调用链中存在匹配的调用帧时返回 `true`
     */
    fun isCalledFrom(fullName: String): Boolean {
        val normalized = fullName.replace('#', '.')
        return stackTrace.any { normalized == "${it.className}.${it.methodName}" }
    }

    /**
     * 判断当前调用链中是否存在指定类的调用帧
     *
     * @param clazz 需要检查的目标类
     * @return 当前调用链中存在匹配的调用帧时返回 `true`
     */
    fun isCalledFrom(clazz: Class<*>): Boolean {
        return isCalledFrom(className = clazz.name)
    }

    /**
     * 判断当前调用链中是否存在指定方法的调用帧
     *
     * @param method 需要检查的方法
     * @return 当前调用链中存在匹配的调用帧时返回 `true`
     */
    fun isCalledFrom(method: Method): Boolean {
        return isCalledFrom(className = method.declaringClass.name, methodName = method.name)
    }

    /**
     * 判断当前调用链中是否存在匹配的调用帧
     *
     * 允许分别指定类名和方法名进行匹配，
     * 两个参数均支持独立匹配，也可以同时指定以进行精确组合匹配
     *
     * 使用示例：
     *
     * ```kotlin
     * if (isCalledFrom(className = "com.example.MainApplication")) {
     *    // 调用链中包含指定类
     * }
     *
     * if (isCalledFrom(methodName = "onCreate")) {
     *    // 调用链中包含指定方法
     * }
     *
     * // 同时按类名和方法名匹配
     * isCalledFrom(className = "com.example.MainApplication", methodName = "onCreate")
     * ```
     *
     * @param className 类名匹配条件
     * @param methodName 方法名匹配条件
     * @return 当前调用链中存在匹配的调用帧时返回 `true`
     */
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