package app.riba.feature.music

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Kit
import app.riba.ui.Palette
import app.riba.ui.Tux
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * A seek bar with the time and the length while TikTok plays a sound on its own.
 *
 * TikTok plays sounds (a sound's page, favourite sounds, sound search) through a
 * few players behind one interface. The patcher reads that interface off
 * MusicPlayer (real name), which plays through android.media.MediaPlayer: which
 * method gives the position, the length, seeks, and starts playing, and which
 * classes are such players (anchor "music.player"). Every such player TikTok
 * makes is remembered, and twice a second the one playing (isPlaying(), a real
 * name) is followed. Favourite sounds play through TikTok's video engine with no
 * picture instead (see EngineNames), followed only while the favourite sounds
 * page is on screen: the feed's photo posts play music the same way. The bar shows while the
 * sound plays, and dragging it seeks. Not in the camera
 * or the editor, which have their own.
 */
object SoundSeek : Feature {
    override val id = "soundseek"

    private const val TAG = "riba_sound_seek"

    /** Screens with their own sound controls. */
    private val SKIP = listOf("shortvideo", "gamora", ".tools.", "VideoRecord", "Edit", "Camera", "live")

    /** Whatever plays the sound now. */
    private interface Source {
        val playing: Boolean
        val position: Long
        val duration: Long
        fun seek(millis: Long)
    }

    /** One of TikTok's sound players, through the names of anchor "music.player". */
    private class Player(player: Any, private val names: Names) : Source {
        private val ref = WeakReference(player)
        fun isOf(other: Any) = ref.get() === other
        private fun int(name: String): Long =
            ref.get()?.let { p -> runCatching { (p.javaClass.getMethod(name).invoke(p) as Number).toLong() }.getOrNull() } ?: 0L
        override val playing get() = ref.get()?.let { p -> runCatching { p.javaClass.getMethod("isPlaying").invoke(p) == true }.getOrDefault(false) } ?: false
        override val position get() = int(names.position)
        override val duration get() = int(names.length)
        override fun seek(millis: Long) {
            val p = ref.get() ?: return
            val m = p.javaClass.methods.firstOrNull { it.name == names.seek && it.parameterTypes.firstOrNull() == Integer.TYPE } ?: return
            runCatching { m.invoke(p, millis.toInt(), *arrayOfNulls<Any>(m.parameterTypes.size - 1)) }
                .onFailure { Diary.w(id, "seek failed", it) }
        }
    }

    private class Names(val position: String, val length: String, val seek: String, val play: String)

    /**
     * TikTok's video engine playing sound alone (favourite sounds). Its position,
     * state and seek are obfuscated in TTVideoEngine, so their names are kept per
     * TikTok version (found by watching a sound play); getDuration(),
     * getVideoWidth() and getVideoHeight() are real names.
     */
    private class EngineNames(val position: String, val state: String, val seek: String)

    private val ENGINE_NAMES = mapOf(
        "48.0.2" to EngineNames(position = "LJFF", state = "LJJLIIIJLLLLLLLZ", seek = "zl"),
    )

    private class Engine(engine: Any, private val names: EngineNames) : Source {
        private val ref = WeakReference(engine)
        private fun int(name: String): Int? = ref.get()?.let { e -> runCatching { e.javaClass.getMethod(name).invoke(e) as Int }.getOrNull() }
        /** Sound only: an engine with no picture reports no size. */
        val soundOnly get() = (int("getVideoWidth") ?: 1) <= 0 && (int("getVideoHeight") ?: 1) <= 0
        override val playing get() = int(names.state) == 1
        override val position get() = (int(names.position) ?: 0).toLong()
        override val duration get() = (int("getDuration") ?: 0).toLong()
        override fun seek(millis: Long) {
            val e = ref.get() ?: return
            val m = e.javaClass.methods.firstOrNull { it.name == names.seek && it.parameterTypes.firstOrNull() == Integer.TYPE } ?: return
            runCatching { m.invoke(e, millis.toInt(), *arrayOfNulls<Any>(m.parameterTypes.size - 1)) }.onFailure { Diary.w(id, "seek failed", it) }
        }
        fun isOf(other: Any) = ref.get() === other
    }

    private val engines = java.util.WeakHashMap<Any, Boolean>()
    private var engineNames: EngineNames? = null

    /**
     * The favourite sounds page (real names). The feed's photo posts play their
     * music through a video engine with no picture too, so an engine counts only
     * while this page is on screen.
     */
    private val FAVOURITES = listOf(
        "com.ss.android.ugc.aweme.favorites.business.music.raven.RavenMusicCollectionFragment",
        "com.ss.android.ugc.aweme.favorites.business.music.MusicCollectionFragment",
    )
    private val favouritePages = java.util.WeakHashMap<Any, Boolean>()

    /** A favourite sounds page is resumed and its view is on screen. */
    private fun favouritesShown(): Boolean = synchronized(favouritePages) { favouritePages.keys.toList() }.any { page ->
        runCatching {
            val c = page.javaClass
            val resumed = c.getMethod("isResumed").invoke(page) == true
            val view = c.getMethod("getView").invoke(page) as? View
            resumed && view != null && view.isShown && view.getGlobalVisibleRect(android.graphics.Rect())
        }.getOrDefault(false)
    }

    private val main = Handler(Looper.getMainLooper())
    private val known = java.util.WeakHashMap<Any, Boolean>()

    /** Follows whichever known player is playing, and shows the bar where it plays. */
    private fun watch(env: Env, names: Names) {
        if (!Prefs.soundSeek) return
        val playing = synchronized(known) { known.keys.toList() }.firstOrNull { p ->
            runCatching { p.javaClass.getMethod("isPlaying").invoke(p) == true }.getOrDefault(false)
        }
        if (playing != null) {
            if ((source as? Player)?.isOf(playing) != true) source = Player(playing, names)
            env.currentActivity?.let { show(it) }
            return
        }
        val en = engineNames ?: return
        if (!favouritesShown()) {
            if (source is Engine) source = null
            return
        }
        val engine = synchronized(engines) { engines.keys.toList() }.firstOrNull { e ->
            Engine(e, en).let { it.soundOnly && it.playing && it.duration > 0 }
        } ?: return
        if ((source as? Engine)?.isOf(engine) != true) source = Engine(engine, en)
        env.currentActivity?.let { show(it) }
    }
    @Volatile private var source: Source? = null

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val anchor = env.target.anchor("music.player") ?: return false.also { Diary.w(id, "no anchor music.player") }
        val (methods, players) = anchor.split('|', limit = 2).takeIf { it.size == 2 } ?: return false
        val n = methods.split(',').takeIf { it.size == 4 } ?: return false
        val names = Names(n[0], n[1], n[2], n[3])
        var hooked = 0
        // Every sound player TikTok makes is remembered (calls into them can be
        // inlined past any hook; a constructor still runs), and the one playing is followed.
        for (cls in players.split(',').mapNotNull(env::findClass)) {
            for (c in cls.declaredConstructors) {
                if (Hooks.after(c) { call -> call.thisObject?.let { synchronized(known) { known[it] = true } } } != null) hooked++
            }
        }
        // Favourite sounds: TikTok's video engine, playing sound only.
        engineNames = ENGINE_NAMES[env.target.tiktokVersion]
        if (engineNames == null) Diary.w(id, "no video engine names for TikTok ${env.target.tiktokVersion}: favourite sounds get no bar")
        env.findClass("com.ss.ttvideoengine.TTVideoEngine")?.takeIf { engineNames != null }?.declaredConstructors?.forEach { c ->
            if (Hooks.after(c) { call -> call.thisObject?.let { synchronized(engines) { engines[it] = true } } } != null) hooked++
        }
        if (engineNames != null) for (cls in FAVOURITES.mapNotNull(env::findClass)) {
            for (c in cls.declaredConstructors) {
                if (Hooks.after(c) { call -> call.thisObject?.let { synchronized(favouritePages) { favouritePages[it] = true } } } != null) hooked++
            }
        }
        main.post(object : Runnable {
            override fun run() {
                runCatching { watch(env, names) }
                main.postDelayed(this, 500)
            }
        })
        Diary.i(id, "$hooked hooks over ${players.split(',').size} sound players")
        return hooked > 0
    }

    private fun show(activity: Activity) {
        if (SKIP.any { activity.javaClass.name.contains(it, ignoreCase = true) }) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return
        if (content.findViewWithTag<View>(TAG) != null) return
        val kit = Kit(activity, Palette.ofTheme(activity))
        content.addView(build(activity), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            // Above the sound page's "Use this sound" buttons and the bottom tabs.
            setMargins(kit.dp(12), 0, kit.dp(12), kit.dp(150))
        })
    }

    private fun build(activity: Activity): View {
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val position = kit.text("0:00", Tux.Font.CAPTION, palette.text)
        val length = kit.text("0:00", Tux.Font.CAPTION, palette.textSecondary).apply { gravity = Gravity.END }
        var dragging = false
        val seek = SeekBar(activity).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) position.text = clock((source?.duration ?: 0) * value / 1000)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    dragging = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    val s = source ?: return
                    s.seek(s.duration * bar.progress / 1000)
                }
            })
        }
        val view = LinearLayout(activity).apply {
            tag = TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(14), kit.dp(6), kit.dp(14), kit.dp(6))
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadius = kit.dp(14).toFloat()
            }
            elevation = kit.dp(6).toFloat()
            visibility = View.GONE
            addView(position, LinearLayout.LayoutParams(kit.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(length, LinearLayout.LayoutParams(kit.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(4) })
        }

        // Follows the player four times a second; hidden while nothing plays.
        val tick = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow) return
                val s = source
                val duration = s?.duration ?: 0
                val shown = s != null && Prefs.soundSeek && s.playing && duration > 0
                view.visibility = if (shown || dragging) View.VISIBLE else View.GONE
                if (shown && !dragging) {
                    val now = s!!.position
                    length.text = clock(duration)
                    position.text = clock(now)
                    seek.progress = (now * 1000 / duration).toInt()
                }
                main.postDelayed(this, 250)
            }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                main.post(tick)
            }

            override fun onViewDetachedFromWindow(v: View) {
                main.removeCallbacks(tick)
            }
        })
        return view
    }

    private fun clock(millis: Long): String {
        val s = (millis / 1000).coerceAtLeast(0)
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }
}
