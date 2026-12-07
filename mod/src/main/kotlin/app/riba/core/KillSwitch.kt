package app.riba.core

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.IBinder
import java.io.File

/**
 * What happens when the mod could not start: TikTok is stopped before any of
 * its code runs, and its components are replaced by the ones below (activities
 * by the kill-switch screen), via the guards the patcher put in front of them.
 */
object KillSwitch {
    /** Why TikTok was stopped, or null while it runs normally. */
    @Volatile
    var reasons: List<String>? = null
        private set

    val engaged: Boolean get() = reasons != null

    fun engage(why: List<String>) {
        reasons = why
        Diary.e("kill", "TikTok stopped: ${why.joinToString("; ")}")
    }

    private fun bypassFile(context: Context) = File(context.filesDir, "riba/bypass")
    /** Asks the next start to run TikTok even if the mod fails. One start only. */
    fun bypassNextStart(context: Context) {
        bypassFile(context).apply { parentFile?.mkdirs() }.writeText("1")
    }

    /** True once after [bypassNextStart]. */
    fun takeBypass(context: Context): Boolean {
        val f = bypassFile(context)
        return f.exists() && f.delete()
    }
}

/** Stand-ins for TikTok's components while it is stopped. They do nothing. */
class StubService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}

class StubReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {}
}

class StubProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
