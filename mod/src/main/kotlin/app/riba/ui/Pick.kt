package app.riba.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.io.File

/**
 * Pictures picked by the user for the mod (a loader, the start screen): the
 * system picker opened from the mod's screen, its answer caught in TikTok's
 * activity (Activity.dispatchActivityResult) by our own request code, the
 * picture copied into the mod's files.
 */
object Pick : Feature {
    override val id = "pick"

    private const val CODE = 0x524A

    @Volatile private var onPicked: ((Uri?) -> Unit)? = null

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean = Activity::class.java.declaredMethods.filter { it.name == "dispatchActivityResult" }.count { m ->
        Hooks.before(m) { call ->
            val code = call.args.firstOrNull { it is Int } as? Int
            if (code != CODE) return@before
            val result = call.args.filterIsInstance<Int>().getOrNull(1)
            val data = call.args.firstOrNull { it is Intent } as? Intent
            val uri = data?.data?.takeIf { result == Activity.RESULT_OK }
            onPicked?.let { done -> runCatching { done(uri) }.onFailure { Diary.e(id, "picked file", it) } }
            onPicked = null
            call.result = null
        } != null
    } > 0

    /** Opens the picker for a picture; [done] gets it, or null. */
    fun image(activity: Activity, done: (Uri?) -> Unit) {
        onPicked = done
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        runCatching { activity.startActivityForResult(intent, CODE) }.onFailure {
            onPicked = null
            done(null)
        }
    }

    /** Copies the picture at [uri] to [target] if it is one. */
    fun keep(context: Context, uri: Uri, target: File): Boolean {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".new")
        context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path, bounds)
        if (bounds.outWidth <= 0) {
            temp.delete()
            return false
        }
        return temp.renameTo(target)
    }

    /** The picture in [file], no bigger than [max] px on its longer side. */
    fun load(file: File, max: Int): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        return runCatching { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull()
    }
}
