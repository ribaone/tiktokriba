package app.riba.feature.text

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Post and comment times the way the user chose (TimeStyle): exact dates
 * instead of "5 min" / "1 d" ago, on comments and wherever TikTok uses the same
 * formatters.
 *
 * The formatters are obfuscated static methods; the patcher finds them as the
 * ones the comment cell hands a comment's time to (anchor "time.format",
 * "Class#method" each, taking the time in milliseconds, sometimes with a
 * Context). Their answer is replaced only when the argument is a moment, not a
 * duration: after 2005.
 */
object ExactDates : Feature {
    override val id = "dates"

    /** 2005-01-01 in milliseconds: anything earlier is not a post or comment time. */
    private const val EARLIEST = 1_104_537_600_000L

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val targets = env.target.anchor("time.format")?.split(',').orEmpty().mapNotNull { entry ->
            val (cls, name) = entry.split('#', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            env.findClass(cls)?.declaredMethods?.firstOrNull {
                it.name == name && it.returnType == String::class.java && it.parameterTypes.firstOrNull() == java.lang.Long.TYPE
            }
        }
        if (targets.isEmpty()) {
            Diary.w(id, "no time formatters (anchor time.format)")
            return false
        }
        val hooked = targets.count { m ->
            Hooks.after(m) { call ->
                val style = TimeStyle.current()
                if (style == TimeStyle.TIKTOK) return@after
                val millis = call.args[0] as? Long ?: return@after
                val tiktok = call.result as? String ?: return@after
                if (millis < EARLIEST) return@after
                call.result = style.format(millis, tiktok)
            } != null
        }
        return hooked > 0
    }

}

/** How post and comment times are shown. */
enum class TimeStyle(val key: String) {
    /** TikTok's own "1 d ago". */
    TIKTOK("tiktok"),

    /** "28 Nov, 13:42" this year, "28 Nov 2024" before. */
    EXACT("exact"),

    /** "28 Nov 2026". */
    DATE("date"),

    /** "28.11.2026 13:42". */
    NUMERIC("numeric"),

    /** TikTok's "1 d ago" with the date: "1 d · 28 Nov". */
    BOTH("both"),
    ;

    /** [millis] as this style shows it; [tiktok] is what TikTok itself would show. */
    fun format(millis: Long, tiktok: String): String {
        val locale = Locale.getDefault()
        val date = Date(millis)
        val thisYear = Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR) ==
            Calendar.getInstance().get(Calendar.YEAR)
        fun f(pattern: String) = SimpleDateFormat(pattern, locale).format(date)
        return when (this) {
            TIKTOK -> tiktok
            EXACT -> f(if (thisYear) "d MMM, HH:mm" else "d MMM yyyy")
            DATE -> f("d MMM yyyy")
            NUMERIC -> f("dd.MM.yyyy HH:mm")
            BOTH -> "$tiktok · " + f(if (thisYear) "d MMM" else "d MMM yyyy")
        }
    }

    companion object {
        fun current(): TimeStyle = entries.firstOrNull { it.key == Prefs.timeStyle } ?: EXACT
    }
}
