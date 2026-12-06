package cc.meteormc.xposedkit

import android.util.Log

object XLog {
    var level = Log.INFO
    private val records = ArrayDeque<LogRecord>()

    fun v(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.VERBOSE, tag, msg, tr)
    }

    fun d(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.DEBUG, tag, msg, tr)
    }

    fun i(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.INFO, tag, msg, tr)
    }

    fun w(tag: String, msg: String, tr: Throwable? = null) {
        print(Log.WARN, tag, msg, tr)
    }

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