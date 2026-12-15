package cc.meteormc.xposedkit

import android.util.Log

/**
 * 模块日志系统
 */
object XLog {
    /** 限制日志输出的最低级别 */
    var level = Log.INFO
    private val records = ArrayDeque<LogRecord>()

    /**
     * 打印一条 VERBOSE 级别日志
     *
     * @param tag 日志标签
     * @param msg 日志消息内容
     * @param tr 异常信息
     */
    fun v(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.VERBOSE, tag, msg, tr)
    }

    /**
     * 打印一条 DEBUG 级别日志
     *
     * @param tag 日志标签
     * @param msg 日志消息内容
     * @param tr 异常信息
     */
    fun d(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.DEBUG, tag, msg, tr)
    }

    /**
     * 打印一条 INFO 级别日志
     *
     * @param tag 日志标签
     * @param msg 日志消息内容
     * @param tr 异常信息
     */
    fun i(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.INFO, tag, msg, tr)
    }

    /**
     * 打印一条 WARN 级别日志
     *
     * @param tag 日志标签
     * @param msg 日志消息内容
     * @param tr 异常信息
     */
    fun w(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.WARN, tag, msg, tr)
    }

    /**
     * 打印一条 ERROR 级别日志
     *
     * @param tag 日志标签
     * @param msg 日志消息内容
     * @param tr 异常信息
     */
    fun e(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.ERROR, tag, msg, tr)
    }

    private fun print(priority: Int, tag: String, msg: String, tr: Throwable?) {
        val record = LogRecord(priority, tag, msg, tr)
        if (priority >= level) {
            XposedKit.engine.printLog(record)
        }

        records.addLast(record)
        while (XposedKit.maxLogRecords >= 0 && records.size > XposedKit.maxLogRecords) {
            records.removeFirst()
        }
    }

    data class LogRecord(
        val priority: Int,
        val tag: String,
        val message: String,
        val exception: Throwable?
    )
}