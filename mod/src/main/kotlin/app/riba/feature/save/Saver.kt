package app.riba.feature.save

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.Reflect
import app.riba.ui.Strings
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Downloads a post's video (clean) or its sound straight from TikTok's CDN and
 * puts it in the phone's gallery / music, without going through TikTok's own
 * download pipeline (which is where the watermark gets added).
 *
 * Video, in order of preference: the address TikTok's model calls
 * download_no_watermark_addr, then the H.264 playback address, then the best
 * playback bitrate, then the plain playback address. Playback copies never carry
 * the watermark. Sound: the post's Music.getPlayUrl().
 */
object Saver {
    enum class Kind { VIDEO, AUDIO, IMAGE }

    fun videoUrls(aweme: Any): List<String> {
        val video = Reflect.call(aweme, "getVideo") ?: return emptyList()
        val best = (Reflect.call(video, "getBitRate") as? List<*>).orEmpty()
            .sortedByDescending { (Reflect.call(it, "getBitRate") as? Int) ?: 0 }
            .flatMap { urls(Reflect.call(it, "getPlayAddr")) }
        return (
            urls(Reflect.call(video, "getDownloadNoWatermarkAddr")) +
                urls(Reflect.call(video, "getPlayAddrH264")) +
                best +
                urls(Reflect.call(video, "getPlayAddr"))
            ).distinct()
    }

    /**
     * A photo post's pictures, in order, each as its candidate addresses:
     * PhotoModeImageInfo.imageList[i].display_image, the copy without the watermark
     * (TikTok's model names that field displayImageNoWatermark).
     */
    fun photoUrls(aweme: Any): List<List<String>> {
        val info = Reflect.call(aweme, "getPhotoModeImageInfo") ?: return emptyList()
        val images = Reflect.field(info, "imageList")?.get(info) as? List<*> ?: return emptyList()
        return images.filterNotNull().map { image ->
            val clean = Reflect.field(image, "displayImageNoWatermark")?.get(image)
            // VVIC opens nowhere but in TikTok, HEIC not everywhere: the others first.
            urls(clean).filterNot { it.contains("vvic") }.sortedBy { it.contains("heic") }
        }.filter { it.isNotEmpty() }
    }

    fun audioUrls(aweme: Any): List<String> = urls(Reflect.call(Reflect.call(aweme, "getMusic"), "getPlayUrl"))

    fun musicTitle(aweme: Any): String? = Reflect.call(Reflect.call(aweme, "getMusic"), "getMusicName") as? String

    fun urls(model: Any?): List<String> =
        (Reflect.call(model, "getUrlList") as? List<*>).orEmpty().filterIsInstance<String>().filter { it.startsWith("http") }

    fun save(context: Context, aweme: Any, kind: Kind) {
        val urls = if (kind == Kind.VIDEO) videoUrls(aweme) else audioUrls(aweme)
        val author = Reflect.call(Reflect.call(aweme, "getAuthor"), "getUniqueId") as? String
        val aid = Reflect.call(aweme, "getAid") as? String ?: System.currentTimeMillis().toString()
        saveUrls(context, urls, listOfNotNull(author, aid).joinToString("_"), kind)
    }

    /** Saves every picture of a photo post, each from the first of its addresses that works. */
    fun savePhotos(context: Context, aweme: Any) {
        val author = Reflect.call(Reflect.call(aweme, "getAuthor"), "getUniqueId") as? String
        val aid = Reflect.call(aweme, "getAid") as? String ?: System.currentTimeMillis().toString()
        savePictures(context, photoUrls(aweme), listOfNotNull(author, aid).joinToString("_"))
    }

    /** Saves every one of [photos] (each as its candidate addresses) as name_1, name_2... */
    fun savePictures(context: Context, photos: List<List<String>>, name: String) {
        val app = context.applicationContext
        val s = Strings.of(context.resources)
        if (photos.isEmpty()) {
            toast(app, s.saveNothing)
            return
        }
        val base = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        toast(app, s.saveStarted)
        Thread({
            val saved = photos.withIndex().count { (i, urls) ->
                urls.any { url ->
                    runCatching { download(app, url, "${base}_${i + 1}", Kind.IMAGE) }
                        .onFailure { Diary.w("save", "$url failed", it) }.getOrDefault(false)
                }
            }
            toast(app, if (saved > 0) s.savedPhotos(saved, photos.size) else s.saveFailed)
        }, "riba-save").start()
    }

    /** Downloads the first of [urls] that works into the gallery / music as [name] (no extension). */
    fun saveUrls(context: Context, urls: List<String>, name: String, kind: Kind, savedText: String? = null) {
        val app = context.applicationContext
        val s = Strings.of(context.resources)
        if (urls.isEmpty()) {
            toast(app, s.saveNothing)
            return
        }
        // Letters of any script stay (a sound is "Author - Title"); only what file names cannot hold goes.
        val base = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').take(120).ifEmpty { "riba" }
        toast(app, s.saveStarted)
        Thread({
            val ok = urls.any { url -> runCatching { download(app, url, base, kind) }.onFailure { Diary.w("save", "$url failed", it) }.getOrDefault(false) }
            val done = savedText ?: when (kind) {
                Kind.VIDEO -> s.savedVideo
                Kind.AUDIO -> s.savedAudio
                Kind.IMAGE -> s.savedImage
            }
            toast(app, if (ok) done else s.saveFailed)
        }, "riba-save").start()
    }

    private fun download(context: Context, url: String, base: String, kind: Kind): Boolean {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", userAgent(context))
        }
        try {
            if (conn.responseCode !in 200..299) {
                Diary.w("save", "HTTP ${conn.responseCode} for $url")
                return false
            }
            val type = conn.contentType?.substringBefore(';')?.trim().orEmpty()
            val (mime, ext) = when {
                kind == Kind.VIDEO -> "video/mp4" to "mp4"
                kind == Kind.IMAGE -> when {
                    type.contains("gif") -> "image/gif" to "gif"
                    type.contains("heic") || type.contains("heif") -> "image/heic" to "heic"
                    type.contains("png") -> "image/png" to "png"
                    type.contains("jpeg") || type.contains("jpg") -> "image/jpeg" to "jpg"
                    else -> "image/webp" to "webp"
                }
                type.contains("mpeg") || type.contains("mp3") -> "audio/mpeg" to "mp3"
                else -> "audio/mp4" to "m4a"
            }
            conn.inputStream.use { write(context, it, "$base.$ext", mime, kind) }
            Diary.i("save", "saved ${kind.name.lowercase(Locale.ROOT)} $base.$ext")
            return true
        } finally {
            conn.disconnect()
        }
    }

    private fun write(context: Context, input: InputStream, name: String, mime: String, kind: Kind) {
        val folder = when (kind) {
            Kind.VIDEO -> Environment.DIRECTORY_MOVIES
            Kind.AUDIO -> Environment.DIRECTORY_MUSIC
            Kind.IMAGE -> Environment.DIRECTORY_PICTURES
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val collection = when (kind) {
                Kind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                Kind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                Kind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/TikTok Riba")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("MediaStore refused $name")
            try {
                resolver.openOutputStream(uri)!!.use { input.copyTo(it) }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(folder), "TikTok Riba").apply { mkdirs() }
            File(dir, name).outputStream().use { input.copyTo(it) }
        }
    }

    /** The text at [url], or null when the server refuses. */
    fun fetchText(context: Context, url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", userAgent(context))
        }
        try {
            if (conn.responseCode !in 200..299) {
                Diary.w("save", "HTTP ${conn.responseCode} for $url")
                return null
            }
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    /** Writes [text] to Download/TikTok Riba as [name]. */
    fun saveText(context: Context, name: String, text: String, savedText: String) {
        val app = context.applicationContext
        val s = Strings.of(context.resources)
        Thread({
            val ok = runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        // Not text/plain: Android would add .txt to the name.
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TikTok Riba")
                    }
                    val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore refused $name")
                    app.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "TikTok Riba").apply { mkdirs() }
                    File(dir, name).writeText(text)
                }
            }.onFailure { Diary.w("save", "could not save $name", it) }.isSuccess
            toast(app, if (ok) savedText else s.saveFailed)
        }, "riba-save").start()
    }

    private fun userAgent(context: Context): String {
        val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val code = pkg?.versionCode ?: 0
        return "com.zhiliaoapp.musically/$code (Linux; U; Android ${Build.VERSION.RELEASE}; ${Locale.getDefault()}; ${Build.MODEL}; Build/${Build.ID})"
    }

    private fun toast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }
}
