package app.riba.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import app.riba.Riba
import app.riba.core.Account
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/** Round avatars by address, small and kept in memory; a letter stands in until one comes, or when its address is dead. */
object Avatars {
    private const val SIDE = 144
    private const val MAX_BYTES = 4 * 1024 * 1024
    private val cache = LruCache<String, Bitmap>(80)
    private val dead: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pool by lazy { Executors.newFixedThreadPool(3) { Thread(it, "riba-avatar").apply { isDaemon = true } } }
    private val main = Handler(Looper.getMainLooper())

    /** The avatar of [name]; the first of [urls] that opens. [on]: the cover it lies on, whose colours the letter then takes. */
    fun view(kit: Kit, name: String, urls: List<String>, on: LangCover.Colour? = null): View {
        val view = object : ImageView(kit.context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            private val letter = name.trimStart('@').firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

            override fun onDraw(canvas: Canvas) {
                if (drawable != null) return super.onDraw(canvas)
                // The same person always has the same colour.
                val colour = on?.let { LangCover.Colour(it.ink, it.paper) } ?: LangCover.of(name.hashCode())
                canvas.drawColor(colour.paper)
                paint.color = colour.ink
                paint.textSize = height * 0.46f
                canvas.drawText(letter, width / 2f, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            }
        }
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.clipToOutline = true
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) = outline.setOval(0, 0, v.width, v.height)
        }
        val known = urls.firstNotNullOfOrNull(cache::get)
        if (known != null) view.setImageBitmap(known)
        else if (urls.any { it !in dead }) pool.execute {
            val bitmap = urls.firstNotNullOfOrNull(::load) ?: return@execute
            main.post { view.setImageBitmap(bitmap) }
        }
        return view
    }

    /** The signed-in account's own. */
    fun own(kit: Kit) = view(kit, "?", Account.avatarUrls(Riba.env))

    private fun load(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        if (url in dead || !url.startsWith("https://")) return null
        return runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            try {
                if (conn.responseCode >= 400) {
                    dead += url
                    return null
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size > MAX_BYTES) return null
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                var sample = 1
                while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= SIDE) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.also { cache.put(url, it) }
    }
}
