package app.riba.feature.server

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Prefs
import app.riba.core.RibaApi
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * Avatar frames: the picture of the frame a user put on (Profiles.Profile.frame),
 * drawn around their avatar wherever TikTok shows it next to their name
 * (comments, the inbox, a video's author, a profile, the chat title).
 *
 * A frame is a square picture SCALE times the avatar's size, the avatar in its
 * middle: a PNG, a WebP, or an animated WebP, which Android plays by itself
 * (AnimatedImageDrawable, Android 9 and later; older ones show its first
 * picture). Pictures are downloaded once and kept on disk: a stored file's
 * name never changes on the server, so a file kept is never stale.
 *
 * The frame is drawn on the avatar's own overlay, just over the avatar and
 * under what TikTok draws over it (see Holder), so TikTok's layouts stay as
 * they are. Others' frames are drawn only while Prefs.othersStyles is on.
 */
object AvatarFrames {
    /** How much wider the frame picture is than the avatar. */
    const val SCALE = 1.25f

    private const val UID = 0x52494146 // "RIAF": whose frame an avatar view is to show
    private const val HOLDER = 0x52494148 // "RIAH": the frame drawn around an avatar view
    private const val MAX_BYTES = 1536 * 1024
    private const val KEEP_FILES = 40

    private val main = Handler(Looper.getMainLooper())
    private val pool by lazy { Executors.newSingleThreadExecutor { Thread(it, "riba-frames").apply { isDaemon = true } } }

    /** Decoded pictures by address, shared by every avatar wearing the frame. Main thread. */
    private val pictures = HashMap<String, Shared>()
    private val loading = HashMap<String, MutableList<(Shared?) -> Unit>>()

    /** Avatar views with a frame on, to redraw them when someone changes theirs. */
    private val shown = WeakHashMap<View, Unit>()

    /** Whether [uid]'s frame and name style are drawn: always your own, others' while the setting is on. */
    fun drawn(uid: String) = Prefs.othersStyles || uid == Account.uid(Riba.env)

    /** Whose avatars on screen may wear a frame. */
    fun uids(): Set<String> = shown.keys.mapNotNull { it.getTag(UID) as? String }.toSet()

    /** Frames on [uid]'s avatar wherever it is on screen, as [profile] says now. Main thread. */
    fun redraw(uid: String, profile: Profiles.Profile) {
        shown.keys.filter { it.getTag(UID) == uid }.forEach { show(it, uid, profile) }
    }

    /** [avatar] shows [uid]: their frame goes around it (or none). Main thread. */
    fun put(avatar: View, uid: String) {
        val before = avatar.getTag(UID)
        avatar.setTag(UID, uid)
        shown[avatar] = Unit
        // A recycled row shows someone else now: their frame, if any, comes when the server answers.
        if (before != uid) (avatar.getTag(HOLDER) as? Holder)?.clear()
        Profiles.get(uid) { profile -> show(avatar, uid, profile) }
    }

    private fun show(avatar: View, uid: String, profile: Profiles.Profile) {
        if (avatar.getTag(UID) != uid) return
        val holder = avatar.getTag(HOLDER) as? Holder
        val url = profile.frame?.iconUrl?.takeIf { drawn(uid) }
        if (url == null) {
            holder?.clear()
            return
        }
        if (holder?.url == url) return
        picture(url) { shared ->
            if (shared == null || avatar.getTag(UID) != uid) return@picture
            val h = avatar.getTag(HOLDER) as? Holder ?: Holder(avatar).also { avatar.setTag(HOLDER, it) }
            h.set(url, shared)
        }
    }

    /**
     * The largest avatar view near [anchor]: in the closest of its parents, up
     * to [levels] steps, that holds one. TikTok's avatars are SmartAvatarImageView
     * and its kin, all named for it.
     */
    fun near(anchor: View, levels: Int): View? {
        var node: View? = anchor
        repeat(levels) {
            val group = node as? ViewGroup
            if (group != null) largest(group)?.let { return it }
            node = node?.parent as? View ?: return null
        }
        return null
    }

    /** The largest avatar view in [root]. */
    fun largest(root: View): View? {
        var best: View? = null
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is ImageView && isAvatar(v.javaClass) && v.width > 0) {
                if (best == null || v.width * v.height > best!!.width * best!!.height) best = v
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return best
    }

    private val avatarClasses = HashMap<Class<*>, Boolean>()

    /**
     * The base of TikTok's avatar views: SmartAvatarImageView's parent class
     * (its name is obfuscated). The feed's and the comments' avatars are other
     * subclasses of it.
     */
    private val avatarBase: Class<*>? by lazy {
        runCatching { Class.forName(SMART_AVATAR, false, Riba.env.classLoader).superclass }.getOrNull()
            ?.takeIf { it != ImageView::class.java && ImageView::class.java.isAssignableFrom(it) }
    }
    private const val SMART_AVATAR = "com.ss.android.ugc.aweme.base.ui.SmartAvatarImageView"

    private fun isAvatar(type: Class<*>): Boolean = avatarClasses.getOrPut(type) {
        if (avatarBase?.isAssignableFrom(type) == true) return@getOrPut true
        var c: Class<*>? = type
        var depth = 0
        while (c != null && depth++ < 4) {
            if (c.simpleName.contains("Avatar")) return@getOrPut true
            c = c.superclass
        }
        false
    }

    /** The picture at [url]: from memory, else from disk, else downloaded. [then] runs on the main thread. */
    fun picture(url: String, then: (Shared?) -> Unit) {
        pictures[url]?.let { return then(it) }
        loading[url]?.let { it += then; return }
        loading[url] = mutableListOf(then)
        pool.execute {
            val drawable = runCatching { decode(file(url)) }.onFailure { Diary.w("frames", "picture failed: ${it.message}") }.getOrNull()
            main.post {
                val shared = drawable?.let(::Shared)
                if (shared != null) pictures[url] = shared
                loading.remove(url)?.forEach { runCatching { it(shared) } }
            }
        }
    }

    private fun file(url: String): File {
        val dir = File(Riba.env.base.filesDir, "riba/frames").apply { mkdirs() }
        val name = url.substringAfterLast('/').substringBefore('?').replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "frame" }
        val file = File(dir, name)
        if (file.isFile && file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val conn = URL(RibaApi.here(url)).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        val part = File(dir, "$name.part")
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) error("larger than ${MAX_BYTES / 1024} KiB")
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (!part.renameTo(file)) error("could not keep it")
        } finally {
            conn.disconnect()
            part.delete()
        }
        // The oldest go when there are too many.
        dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP_FILES)?.forEach { it.delete() }
        return file
    }

    /** At most this many pixels on a side: a frame is never drawn larger. */
    private const val SIDE = 512

    private fun decode(file: File): Drawable {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val side = maxOf(info.size.width, info.size.height)
                if (side > SIDE) decoder.setTargetSize(info.size.width * SIDE / side, info.size.height * SIDE / side)
            }
        }
        val bitmap = BitmapFactory.decodeFile(file.path) ?: error("not a picture")
        return BitmapDrawable(Riba.env.base.resources, bitmap)
    }

    /**
     * One decoded picture drawn around many avatars: each [Piece] draws it at its
     * own place by moving the canvas, so its bounds stay its own size; an
     * animation asks every piece to redraw.
     */
    class Shared(val drawable: Drawable) : Drawable.Callback {
        private val pieces = WeakHashMap<Piece, Unit>()
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: SIDE
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: SIDE

        init {
            drawable.setBounds(0, 0, width, height)
            drawable.callback = this
            if (Build.VERSION.SDK_INT >= 28 && drawable is AnimatedImageDrawable) drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            (drawable as? Animatable)?.start()
        }

        fun piece() = Piece(this).also { pieces[it] = Unit }

        override fun invalidateDrawable(who: Drawable) {
            pieces.keys.toList().forEach { it.invalidateSelf() }
        }

        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
            main.postAtTime(what, who, `when`)
        }

        override fun unscheduleDrawable(who: Drawable, what: Runnable) {
            main.removeCallbacks(what, who)
        }
    }

    /** [shared] drawn in this drawable's bounds. */
    class Piece(private val shared: Shared) : Drawable() {
        var hidden = false

        override fun draw(canvas: Canvas) {
            if (hidden) return
            val b = bounds
            if (b.isEmpty) return
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            canvas.scale(b.width() / shared.width.toFloat(), b.height() / shared.height.toFloat())
            shared.drawable.draw(canvas)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /**
     * The frame around one avatar view. It is drawn on the avatar's own overlay,
     * right after the avatar: whatever TikTok puts over the avatar (the "+" of a
     * story, a live ring, a follow button) stays over the frame. The frame is
     * larger than the avatar, so the parents between the avatar and the first
     * one with room for it stop cutting their children at their edges (as they
     * were when the frame comes off). An avatar cut to a circle by its outline
     * would cut the frame too: around one of those, the frame goes on that
     * parent's overlay instead, over everything.
     */
    private class Holder(val avatar: View) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        var url: String? = null
        private var piece: Piece? = null
        /** Whose overlay the frame is on: the avatar, or a parent. */
        private var owner: View? = null
        /** Parents told not to cut, with how they were. */
        private val opened = ArrayList<Triple<ViewGroup, Boolean, Boolean>>()
        private var observer: ViewTreeObserver? = null
        private val placed = Rect()

        init {
            avatar.addOnAttachStateChangeListener(this)
            if (avatar.isAttachedToWindow) onViewAttachedToWindow(avatar)
        }

        fun set(url: String, shared: Shared) {
            off()
            this.url = url
            piece = shared.piece()
            place()
        }

        fun clear() {
            off()
            url = null
            piece = null
        }

        private fun off() {
            piece?.let { p -> owner?.let { o -> o.overlay.remove(p); o.invalidate() } }
            owner = null
            for ((group, children, padding) in opened) {
                group.clipChildren = children
                group.clipToPadding = padding
            }
            opened.clear()
            placed.setEmpty()
        }

        override fun onViewAttachedToWindow(v: View) {
            observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            place()
        }

        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            off()
        }

        override fun onPreDraw(): Boolean {
            runCatching { place() }
            return true
        }

        private fun place() {
            val piece = piece ?: return
            if (!avatar.isAttachedToWindow || avatar.width == 0) return
            val room = pick() ?: return
            val at = offset(avatar, room) ?: return off()
            val owner = owner ?: attach(room, piece)
            val sx = avatar.scaleX.takeIf { it > 0f } ?: 1f
            val sy = avatar.scaleY.takeIf { it > 0f } ?: 1f
            val size = minOf(avatar.width * sx, avatar.height * sy)
            val cx = at.x + avatar.width / 2f
            val cy = at.y + avatar.height / 2f
            // As large as asked, but not past the edges of the parent with room (it would be cut there), and never smaller than the avatar.
            val fits = 2 * minOf(cx, cy, room.width - cx, room.height - cy)
            val side = (size * SCALE).coerceAtMost(fits).coerceAtLeast(size)
            val r = if (owner === avatar) {
                // In the avatar's own (unscaled) pixels, round its middle.
                val w = side / sx
                val h = side / sy
                Rect(((avatar.width - w) / 2).toInt(), ((avatar.height - h) / 2).toInt(), ((avatar.width + w) / 2).toInt(), ((avatar.height + h) / 2).toInt())
            } else {
                Rect((cx - side / 2).toInt(), (cy - side / 2).toInt(), (cx + side / 2).toInt(), (cy + side / 2).toInt())
            }
            // On the avatar's overlay it hides with the avatar; on a parent's, it is told.
            val hidden = owner !== avatar && (!avatar.isShown || avatar.alpha < 0.05f)
            if (r != placed || piece.hidden != hidden) {
                placed.set(r)
                piece.bounds = r
                piece.hidden = hidden
                owner.invalidate()
            }
        }

        private fun attach(room: ViewGroup, piece: Piece): View {
            val owner: View = if (avatar.clipToOutline) room else {
                var group = avatar.parent as? ViewGroup
                while (group != null) {
                    opened += Triple(group, group.clipChildren, group.clipToPadding)
                    group.clipChildren = false
                    group.clipToPadding = false
                    if (group === room) break
                    group = group.parent as? ViewGroup
                }
                avatar
            }
            owner.overlay.add(piece)
            this.owner = owner
            return owner
        }

        /** The first parent, up to four steps up, with room for the whole frame around the avatar; else the roomiest. */
        private fun pick(): ViewGroup? {
            var node = avatar.parent as? ViewGroup
            var fallback: ViewGroup? = null
            val side = minOf(avatar.width, avatar.height) * SCALE
            repeat(4) {
                val group = node ?: return fallback
                val at = offset(avatar, group) ?: return fallback
                val cx = at.x + avatar.width / 2f
                val cy = at.y + avatar.height / 2f
                if (minOf(cx, cy, group.width - cx, group.height - cy) * 2 >= side) return group
                if (fallback == null) fallback = group
                node = group.parent as? ViewGroup
            }
            return fallback
        }
    }

    /** Where [view] is inside [host] (with translations), or null when it is not in it any more. */
    private fun offset(view: View, host: View): PointF? {
        var x = 0f
        var y = 0f
        var v = view
        while (v !== host) {
            val parent = v.parent as? View ?: return null
            x += v.left + v.translationX - parent.scrollX
            y += v.top + v.translationY - parent.scrollY
            v = parent
        }
        return PointF(x, y)
    }
}
