package app.riba.feature.details

import android.app.Activity
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.Reflect
import app.riba.feature.feed.FeedFilter
import app.riba.feature.region.Countries
import app.riba.ui.Glyph
import app.riba.ui.InfoSheet
import app.riba.ui.Strings
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

/**
 * A post's numbers and facts, from TikTok's own model (real getter and field
 * names on Aweme, AwemeStatistics, AwemeStatus, AwemeControl, InteractPermission,
 * AwemeRiskModel, Video, BitRate, Music, User): views and reactions with the
 * engagement rate and views per hour; when, where and in which language it was
 * published, how long and how sharp it is; why it is in the feed (its place in
 * the batch, its source); what others may do with it; who may see it and what
 * holds it back; its sound; who posted it; its ids and the whole post as JSON.
 * Only what the post says is shown. A tap on a row copies it.
 */
class DetailsSheet private constructor(activity: Activity, private val aweme: Any) : InfoSheet(activity) {
    override fun title() = s.detailsTitle

    override fun fill() {
        val stats = Reflect.call(aweme, "getStatistics")
        fun count(name: String) = Reflect.call(stats, name) as? Long
        val views = count("getPlayCount")
        val likes = count("getDiggCount")
        val comments = count("getCommentCount")
        val shares = count("getShareCount")
        val saves = count("getCollectCount")
        val created = (Reflect.call(aweme, "getCreateTime") as? Long)?.takeIf { it > 0 }?.times(1000)
        val hours = created?.let { ((System.currentTimeMillis() - it) / 3_600_000.0).coerceAtLeast(1.0) }
        val reactions = listOfNotNull(likes, comments, shares, saves).sum()
        val er = if (views != null && views > 0) reactions * 100.0 / views else null

        section(
            s.detailsStats,
            row(s.detailsViews, views?.let(::number), Glyph::eye),
            row(s.detailsPerHour, if (views != null && hours != null) "≈ " + number((views / hours).toLong()) else null, Glyph::clock),
            row(s.detailsEngagement, er?.let { String.format(Locale.getDefault(), "%.2f %%", it) }, Glyph::chart),
            row(s.detailsLikes, likes?.let(::number), Glyph::heart),
            row(s.detailsComments, comments?.let(::number), Glyph::bubble),
            row(s.detailsShares, shares?.let(::number), Glyph::link),
            row(s.detailsSaves, saves?.let(::number), Glyph::download),
        )

        val region = (Reflect.call(aweme, "getRegion") as? String)?.uppercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        val country = region?.let(Countries::byIso)?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: region
        val video = Reflect.call(aweme, "getVideo")
        val duration = (Reflect.call(video, "getDuration") as? Int)?.takeIf { it > 0 }
        section(
            s.detailsPublication,
            row(s.detailsPublished, created?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }, Glyph::clock),
            row(s.detailsAge, hours?.let { age(it, s) }, Glyph::clock),
            row(s.detailsRegion, country, Glyph::globe),
            row(s.detailsLanguage, (Reflect.call(aweme, "getDescLanguage") as? String)?.takeIf { it.isNotBlank() && it != "un" }
                ?.let { Locale.forLanguageTag(it).getDisplayLanguage(s.locale).ifBlank { it } }, Glyph::bubble),
            row(s.detailsDuration, duration?.let { String.format(Locale.getDefault(), "%.1f %s", it / 1000.0, s.seconds) }, Glyph::seek),
            row(s.detailsQuality, quality(video), Glyph::quality),
        )

        // Why it is in your feed: where in the batch the server sent it, and from which source.
        val batchIndex = field(aweme, "batchIndex") as? Int
        section(
            s.detailsWhy,
            row(s.detailsPosition, batchIndex?.takeIf { it >= 0 }?.let { (it + 1).toString() }, Glyph::chart),
            row(s.detailsSource, (field(aweme, "mItemDistributeSource") as? String)?.takeIf { it.isNotBlank() }, Glyph::link),
        )

        val status = Reflect.call(aweme, "getStatus")
        val control = field(aweme, "_awemeControl")
        val interact = field(aweme, "interactPermission")
        fun can(vararg values: Any?): String? {
            val known = values.filterNotNull()
            if (known.isEmpty()) return null
            return if (known.all { it == true || it == 0 }) s.allowed else s.notAllowed
        }
        section(
            s.detailsPermissions,
            row(s.detailsComments, can(field(status, "isAllowComment"), field(control, "canComment")), Glyph::bubble),
            row(s.detailsSharing, can(field(status, "isAllowShare"), field(control, "canShare")), Glyph::link),
            row(s.detailsDownload, can(field(status, "downloadStatus")), Glyph::download),
            row(s.detailsDuet, can(field(interact, "duet")), Glyph::seek),
            row(s.detailsStitch, can(field(interact, "stitch")), Glyph::seek),
        )

        val risk = field(aweme, "awemeRiskModel")
        val geo = (field(aweme, "geofencingRegions") as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() }
        section(
            s.detailsDistribution,
            row(s.detailsAudience, when (field(status, "privateStatus") as? Int) {
                0 -> s.audienceEveryone
                1 -> s.audienceAuthor
                2 -> s.audienceFriends
                else -> null
            }, Glyph::eye),
            row(s.detailsReview, if (field(status, "isInReviewing") == true) s.yes else null, Glyph::shield),
            row(s.detailsRestricted, if (field(status, "isProhibited") == true) s.yes else null, Glyph::warning),
            row(s.detailsWarning, (field(risk, "content") as? String)?.takeIf { field(risk, "isWarn") == true && it.isNotBlank() }, Glyph::warning),
            row(s.detailsCountries, geo?.takeIf { it.isNotEmpty() }?.joinToString(", ") { iso ->
                Countries.byIso(iso.uppercase(Locale.ROOT))?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: iso
            }, Glyph::globe),
            row(s.detailsAd, if (FeedFilter.isAd(aweme) || field(aweme, "hasEverAdvertised") == true) s.yes else null, Glyph::noAds),
        )

        val music = Reflect.call(aweme, "getMusic")
        val musicName = Reflect.call(music, "getMusicName") as? String
        val musicAuthor = Reflect.call(music, "getAuthorName") as? String
        section(
            s.detailsSound,
            row(s.detailsSoundName, listOfNotNull(musicName, musicAuthor).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }, Glyph::note),
            row(s.detailsSoundId, Reflect.call(music, "getMid") as? String, Glyph::document),
        )

        val author = Reflect.call(aweme, "getAuthor")
        section(
            s.detailsAuthor,
            row(s.detailsUsername, (Reflect.call(author, "getUniqueId") as? String)?.let { "@$it" }, Glyph::link),
            row(s.detailsUid, Reflect.call(author, "getUid") as? String, Glyph::document),
        )
        section(
            s.detailsIds,
            row(s.detailsVideoId, Reflect.call(aweme, "getAid") as? String, Glyph::document),
            row(s.detailsLink, (Reflect.call(aweme, "getShareUrl") as? String)?.substringBefore('?'), Glyph::link),
            kit.row(s.detailsJson, s.detailsJsonHint, Glyph.document(palette.text), end = null) {
                json()?.let { copy(it) } ?: Toast.makeText(activity, s.detailsJsonFailed, Toast.LENGTH_SHORT).show()
            },
        )
    }

    /** "1080×1920 · 30 fps" of the best encoding offered, else the video's own size. */
    private fun quality(video: Any?): String? {
        video ?: return null
        val best = (Reflect.call(video, "getBitRate") as? List<*>)?.filterNotNull()?.maxByOrNull { rate ->
            val addr = Reflect.call(rate, "getPlayAddr")
            ((Reflect.call(addr, "getWidth") as? Int) ?: 0).toLong() * ((Reflect.call(addr, "getHeight") as? Int) ?: 0)
        }
        val addr = best?.let { Reflect.call(it, "getPlayAddr") }
        val w = (Reflect.call(addr, "getWidth") as? Int)?.takeIf { it > 0 } ?: (Reflect.call(video, "getWidth") as? Int)
        val h = (Reflect.call(addr, "getHeight") as? Int)?.takeIf { it > 0 } ?: (Reflect.call(video, "getHeight") as? Int)
        if (w == null || h == null || w <= 0 || h <= 0) return null
        val fps = best?.let { runCatching { Reflect.field(it, "fps")?.getLong(it) }.getOrNull() }?.takeIf { it > 0 }
        return "$w×$h" + (fps?.let { " · $it fps" } ?: "")
    }

    /** A field of TikTok's model by its (real, Gson-mapped) name, or null. */
    private fun field(obj: Any?, name: String): Any? = obj?.let { runCatching { Reflect.field(it, name)?.get(it) }.getOrNull() }

    private fun age(hours: Double, s: Strings): String =
        if (hours < 48) s.hoursOld(hours.toLong()) else s.daysOld((hours / 24).toLong())

    /** The whole post as TikTok's own JSON (its Gson, through its GsonProtectorUtils). */
    private fun json(): String? = runCatching {
        val loader = aweme.javaClass.classLoader
        val gson = Class.forName("com.google.gson.Gson", true, loader).getDeclaredConstructor().newInstance()
        val utils = Class.forName("com.bytedance.mt.protector.impl.GsonProtectorUtils", true, loader)
        utils.getMethod("toJson", gson.javaClass, Any::class.java).invoke(null, gson, aweme) as? String
    }.onFailure { Diary.w("details", "no JSON", it) }.getOrNull()


    private fun number(n: Long): String = NumberFormat.getIntegerInstance().format(n)

    companion object {
        fun show(activity: Activity, aweme: Any) {
            activity.runOnUiThread {
                runCatching { DetailsSheet(activity, aweme).show() }.onFailure { Diary.e("details", "could not show", it) }
            }
        }
    }
}
