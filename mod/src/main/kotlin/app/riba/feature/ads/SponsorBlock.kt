package app.riba.feature.ads

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.widget.SeekBar
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.text.Captions
import app.riba.feature.text.Subtitles
import app.riba.hook.Hooks
import app.riba.ui.SkippedChip
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Skips the adverts authors read out inside their videos: the lines of the
 * subtitles with words from the person's list, see AdWords. It all happens on
 * the phone; only TikTok's own subtitle file is downloaded.
 *
 * The feed's player (anchor "player.current") tells the position, the length
 * and, through the method in anchor "player.video", the id of the video it
 * plays. The video itself, with its subtitles, is remembered when the player is
 * handed it. While a screen of TikTok's is open the player is asked a few times
 * a second, and an advert reached is jumped over, with a button to go back. The
 * adverts are drawn on the video's seek bar after it draws itself: the bar is
 * what getMutableSeekBar() (real name) of anchor "seekbar" returns.
 */
object SponsorBlock : Feature {
    override val id = "sponsor"

    private const val VIDEO = "com.ss.android.ugc.aweme.feed.model.Video"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"

    private const val LOOK_MS = 300L
    /** Looks this often at most, right before an advert. */
    private const val SOONEST_MS = 30L
    /** Jumps may start this much early, so that the first word is not heard. */
    private const val LEAD_MS = 100L
    /** This close to an advert's end there is nothing left to skip. */
    private const val TAIL_MS = 300L
    private const val KEPT = 100
    private const val TRIES = 3
    private const val RETRY_MS = 5_000L

    /** The video playing now and the adverts in it. */
    private class Now(val video: String, val segments: List<AdWords.Segment>, val duration: Long)

    /** A video's subtitles; [cues] is null until they are read. */
    private class Lines {
        @Volatile var cues: List<Captions.Cue>? = null
        var tries = 0
        var askedAt = 0L
        /** The list last searched with, and what it found. */
        var by: Phrases? = null
        @Volatile var segments: List<AdWords.Segment> = emptyList()
    }

    private class Recent<T> : LinkedHashMap<String, T>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, T>) = size > KEPT
    }

    @Volatile private var now: Now? = null
    private var current: Method? = null
    private var videoOf: Method? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val loader by lazy { Handler(HandlerThread("riba-ads").apply { start() }.looper) }

    /** Videos the player was handed, by id. */
    private val videos = Recent<Any>()
    /** Main thread only, like everything below. */
    private val lines = Recent<Lines>()

    private var words: List<String>? = null
    private var phrases = Phrases(emptyList())

    /** The advert just jumped over: a jump can land a little early, and must not repeat until the video has left it. */
    private var jumped: AdWords.Segment? = null
    /** Adverts the person went back to: they play until another video comes. */
    private val wanted = HashSet<AdWords.Segment>()

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val player = env.target.anchor("player.current")?.split('#')?.takeIf { it.size == 2 }
        val cls = player?.let { env.findClass(it[0]) }
        current = cls?.let { c -> runCatching { c.getDeclaredMethod(player[1]).apply { isAccessible = true } }.getOrNull() }
        videoOf = cls?.let { c -> env.target.anchor("player.video")?.let { name -> runCatching { c.getMethod(name) }.getOrNull() } }
        if (cls == null || current == null || videoOf == null) {
            Diary.w(id, "no player or no way to its video")
            return false
        }
        val handed = cls.declaredMethods.filter { !Modifier.isAbstract(it.modifiers) }.count { method ->
            val at = method.parameterTypes.indexOfFirst { it.name == VIDEO || it.name == AWEME }
            at >= 0 && Hooks.before(method) { call -> remember(call.args[at]) } != null
        }
        val bars = env.target.anchor("seekbar")?.split(',')?.mapNotNull(env::findClass).orEmpty().mapNotNull { bar ->
            runCatching { bar.getMethod("getMutableSeekBar").returnType.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull()
        }.distinct().count { draw ->
            Hooks.after(draw) { call -> paint(call.thisObject as? SeekBar ?: return@after, call.args[0] as Canvas) } != null
        }
        main.post(object : Runnable {
            override fun run() {
                val activity = env.currentActivity
                var next = LOOK_MS
                if (Prefs.sponsorBlock && activity != null) {
                    runCatching { next = look(activity) }.onFailure { Diary.w(id, "could not look", it) }
                } else {
                    now = null
                }
                main.postDelayed(this, next)
            }
        })
        Diary.i(id, "$handed ways to the player, $bars seek bar(s)")
        return handed > 0
    }

    private fun remember(handed: Any?) {
        val video = if (handed?.javaClass?.name == VIDEO) handed else Reflect.call(handed, "getVideo") ?: return
        val aid = Reflect.call(video, "getAid") as? String ?: return
        synchronized(videos) { videos[aid] = video }
    }

    private fun millis(player: Any, name: String) = (Reflect.call(player, name) as? Number)?.toLong() ?: 0L

    /** Skips the advert the video is in, if any; returns when to look again. */
    private fun look(activity: Activity): Long {
        val player = current?.invoke(null) ?: return LOOK_MS
        val video = (videoOf?.invoke(player) as? String)?.takeIf { it.isNotEmpty() }
        val duration = millis(player, "getDuration")
        if (video == null || duration <= 0) {
            now = null
            return LOOK_MS
        }
        if (now?.video != video) {
            jumped = null
            wanted.clear()
        }
        val segments = segments(activity.applicationContext, video, duration)
        now = Now(video, segments, duration)
        if (segments.isEmpty() || Reflect.call(player, "isPlaying") != true) return LOOK_MS
        val position = millis(player, "getCurrentPosition")
        val here = reached(segments, position)
        if (here != jumped) jumped = null
        if (here == null) {
            // Right at the start of the next one, not up to a whole look late.
            val ahead = segments.firstOrNull { it.start > position } ?: return LOOK_MS
            val speed = (Reflect.call(player, "getSpeed") as? Float)?.takeIf { it > 0 } ?: 1f
            return ((ahead.start - LEAD_MS - position) / speed).toLong().coerceIn(SOONEST_MS, LOOK_MS)
        }
        if (here == jumped || here in wanted) return LOOK_MS
        jumped = here
        seek(here.end)
        Diary.i(id, "skipped ${here.end - position} ms: ${here.word}")
        SkippedChip.show(activity, here.word) {
            if (now?.video == video) {
                wanted += here
                seek(here.start)
            }
        }
        return LOOK_MS
    }

    /** The adverts in [video]; none until its subtitles are read. */
    private fun segments(app: Context, video: String, duration: Long): List<AdWords.Segment> {
        val list = Prefs.adWords
        if (list != words) {
            words = list
            phrases = Phrases(list)
        }
        val search = phrases
        if (search.isEmpty) return emptyList()
        val known = lines.getOrPut(video) { Lines() }
        val cues = known.cues
        if (cues == null) {
            load(app, video, known)
            return emptyList()
        }
        if (known.by !== search) {
            known.by = search
            known.segments = emptyList()
            loader.post {
                val found = runCatching { AdWords.find(cues, search, duration) }.onFailure { Diary.w(id, "could not search $video", it) }.getOrDefault(emptyList())
                known.segments = found
                if (found.isNotEmpty()) Diary.i(id, "$video: " + found.joinToString { "${it.start}-${it.end} ${it.word}" })
            }
        }
        return known.segments
    }

    private fun load(app: Context, video: String, into: Lines) {
        val at = System.currentTimeMillis()
        if (into.tries >= TRIES || at - into.askedAt < RETRY_MS) return
        val model = synchronized(videos) { videos[video] } ?: return
        into.tries++
        into.askedAt = at
        loader.post {
            // The words the author says, not a translation of them.
            val track = Subtitles.tracks(model).firstOrNull()
            into.cues = if (track == null) emptyList() else Subtitles.read(app, track)
        }
    }

    /** The advert the video is in at [position], unless it is as good as over. */
    fun reached(segments: List<AdWords.Segment>, position: Long): AdWords.Segment? =
        segments.firstOrNull { position >= it.start - LEAD_MS && position < it.end - TAIL_MS }

    /** Takes the video playing to [millis]. */
    private fun seek(millis: Long) {
        val player = runCatching { current?.invoke(null) }.getOrNull() ?: return
        val duration = millis(player, "getDuration").takeIf { it > 0 } ?: return
        // Not to the very end: the player stops there instead of starting over.
        val percent = millis.coerceIn(0, (duration - TAIL_MS / 2).coerceAtLeast(0)) * 100f / duration
        runCatching { player.javaClass.getMethod("seek", java.lang.Float.TYPE).invoke(player, percent) }
            .onFailure { Diary.w(id, "seek failed", it) }
    }

    private val paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC300.toInt() } }

    private fun paint(bar: SeekBar, canvas: Canvas) {
        val playing = now ?: return
        if (playing.segments.isEmpty()) return
        val left = bar.paddingLeft.toFloat()
        val width = bar.width - bar.paddingLeft - bar.paddingRight
        val middle = bar.paddingTop + (bar.progressDrawable?.bounds?.exactCenterY() ?: return)
        val half = bar.resources.displayMetrics.density * 1.25f
        for (segment in playing.segments) {
            val from = left + width * segment.start.toFloat() / playing.duration
            val to = left + width * (segment.end.toFloat() / playing.duration).coerceAtMost(1f)
            canvas.drawRect(from, middle - half, to, middle + half, paint)
        }
    }
}
