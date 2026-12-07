package app.riba.core

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The mod's own log. Everything goes to logcat under "Riba"; the main process
 * also keeps it in a file that survives a crash, so it can be read and copied
 * from the mod's screen after the fact.
 */
object Diary {
    private const val TAG = "Riba"
    private const val LIMIT = 256 * 1024

    private var file: File? = null
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun init(context: Context, keepFile: Boolean) {
        if (!keepFile) return
        file = File(context.filesDir, "riba/diary.log").also { it.parentFile?.mkdirs() }
    }

    fun i(tag: String, message: String) = write(Log.INFO, tag, message, null)
    fun w(tag: String, message: String, t: Throwable? = null) = write(Log.WARN, tag, message, t)
    fun e(tag: String, message: String, t: Throwable? = null) = write(Log.ERROR, tag, message, t)

    fun read(): String = runCatching { file?.readText() }.getOrNull().orEmpty()

    fun clear() {
        runCatching { file?.writeText("") }
    }

    private fun write(level: Int, tag: String, message: String, t: Throwable?) {
        val text = if (t != null) "$message\n${Log.getStackTraceString(t)}" else message
        Log.println(level, TAG, "[$tag] $text")
        val f = file ?: return
        val mark = when (level) {
            Log.ERROR -> 'E'
            Log.WARN -> 'W'
            else -> 'I'
        }
        synchronized(this) {
            runCatching {
                if (f.length() > LIMIT) f.writeText(f.readText().takeLast(LIMIT / 2))
                f.appendText("${time.format(Date())} $mark [$tag] $text\n")
            }
        }
    }
}
