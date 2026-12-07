package app.riba.feature.text

import android.app.Activity
import app.riba.BuildConfig
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Reflect
import app.riba.feature.region.Countries
import app.riba.ui.Glyph
import app.riba.ui.InfoSheet
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

/**
 * What TikTok's User model says about a profile (real getter names): the
 * account's region, when it was created, when its username, name and bio last
 * changed, its language and place, its numbers, linked accounts and ids. TikTok
 * sends more about your own account than about others', so only what is there
 * is shown. For others the rest comes from their page on tiktok.com (TikTokWeb):
 * when the username and name were last changed, the region, the exact sign-up
 * time; until it loads, or without it, the creation date comes from the UID,
 * whose top 32 bits are the sign-up time in seconds. Tokens, phone numbers and
 * e-mail addresses are never shown.
 */
class ProfileInfoSheet private constructor(activity: Activity, private val user: Any) : InfoSheet(activity) {
    override fun title() = s.profileInfo

    /** For someone else: what their page on tiktok.com says (null while it loads). */
    private var web: TikTokWeb.Result? = null
    private var asked = false

    override fun fill() {
        val uid = text("getUid")?.takeIf { it != "0" }
        if (!asked) {
            asked = true
            if (BuildConfig.DEV) dump()
            // Your own account: the app already has it all.
            if (uid != null && uid != Account.uid(Riba.env)) {
                web = TikTokWeb.cached(uid)
                if (web == null) TikTokWeb.get(Riba.env, uid, text("getUniqueId")) { result ->
                    web = result
                    refill()
                }
            } else {
                web = TikTokWeb.Result.Missing
            }
        }
        val page = (web as? TikTokWeb.Result.Found)?.account
        when (web) {
            null -> status(s.profileWebLoading)
            is TikTokWeb.Result.Failed -> status(s.profileWebFailed)
            else -> {}
        }

        val sent = time(call("getCreateTime")) ?: time(call("getRegisterTime")) ?: time(page?.seconds("createTime"))
        // TikTok sends the sign-up date only for your own account; for others it is in the UID.
        val fromUid = if (sent == null) uid?.toLongOrNull()?.let { time(it ushr 32) } else null
        val created = sent ?: fromUid
        val region = text("getAccountRegion") ?: text("getRegion") ?: page?.text("region")
        section(
            s.profileAccount,
            row(s.profileRegion, region?.let(::country), Glyph::globe),
            row(s.profileCreated, created?.let(::date), Glyph::clock),
            row(s.profileAge, created?.let(::age), Glyph::clock),
            row(s.profileAccess, ((call("isPrivateAccount") as? Boolean) ?: page?.flag("privateAccount"))?.let { if (it) s.profilePrivate else s.profilePublic }, Glyph::shield),
            row(s.profileVerified, verified(), Glyph::check),
            note = if (fromUid != null) s.profileCreatedFromUid else null,
        )
        section(
            s.profileChanges,
            row(s.profileUsernameChanged, (time(call("getHandleModified")) ?: time(page?.seconds("uniqueIdModifyTime")))?.let(::date), Glyph::link),
            row(s.profileNameChanged, (time(call("getNickNameModifyTs")) ?: time(page?.seconds("nickNameModifyTime")))?.let(::date), Glyph::document),
            row(s.profileBioChanged, time(call("getSignatureModifyTime"))?.let(::date), Glyph::note),
        )
        section(
            s.profilePlace,
            row(s.profileLanguage, (text("getLanguage") ?: page?.text("language"))?.let(::language), Glyph::bubble),
            row(s.profileBioLanguage, text("getSignatureLanguage")?.let(::language), Glyph::bubble),
            row(s.profileCountry, (text("getIsoCountryCode") ?: text("getCountry"))?.let(::country), Glyph::globe),
            row(s.profileCity, listOfNotNull(text("getCityName"), text("getProvince"), text("getDistrict")).distinct().joinToString(", ").ifBlank { null }, Glyph::globe),
            row(s.profileLocation, text("getBioLocation"), Glyph::globe),
            row(s.profileLastActive, time(call("getLastActiveTime"))?.let(::dateTime), Glyph::clock),
        )
        section(
            s.profileNumbers,
            row(s.profileFollowers, count("getFollowerCount") ?: number(page?.count("followerCount")), Glyph::heart),
            row(s.profileFollowing, count("getFollowingCount") ?: number(page?.count("followingCount")), Glyph::heart),
            row(s.profileLikes, count("getTotalFavorited") ?: number(page?.count("heartCount", "heart")), Glyph::heart),
            row(s.profileVideos, count("getAwemeCount") ?: number(page?.count("videoCount")), Glyph::seek),
            row(s.profileLiked, count("getFavoritingCount") ?: number(page?.count("diggCount")), Glyph::heart),
            row(s.profileFriends, count("getFriendCount") ?: number(page?.count("friendCount")), Glyph::heart),
        )
        section(
            s.profileLinked,
            row("Instagram", text("getInsId"), Glyph::link),
            row("YouTube", text("getYoutubeChannelTitle"), Glyph::link),
            row("X", text("getTwitterName"), Glyph::link),
            row(s.profileBioLink, text("getBioUrl"), Glyph::link),
        )
        section(
            s.detailsIds,
            row(s.detailsUsername, text("getUniqueId")?.let { "@$it" }, Glyph::link),
            row("UID", text("getUid")?.takeIf { it != "0" }, Glyph::document),
            row("sec_uid", text("getSecUid"), Glyph::document),
            row(s.profileShortId, text("getShortId")?.takeIf { it != "0" }, Glyph::document),
        )
        if (page != null) status(s.profileWebNote)
    }

    private fun call(name: String): Any? = runCatching { Reflect.call(user, name) }.getOrNull()

    private fun text(name: String): String? = (call(name) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun count(name: String): String? = number((call(name) as? Number)?.toLong())

    private fun number(n: Long?): String? = n?.takeIf { it > 0 }?.let { NumberFormat.getIntegerInstance().format(it) }

    /** Epoch milliseconds from TikTok's seconds or milliseconds; nothing before TikTok existed. */
    private fun time(value: Any?): Long? {
        val n = (value as? Number)?.toLong()?.takeIf { it > 0 } ?: return null
        val ms = if (n > 100_000_000_000L) n else n * 1000
        return ms.takeIf { it > 1_388_534_400_000L && it < System.currentTimeMillis() + 86_400_000L }
    }

    private fun date(ms: Long): String = DateFormat.getDateInstance(DateFormat.LONG, s.locale).format(Date(ms))

    private fun dateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, s.locale).format(Date(ms))

    /** "3 years 2 months" or "45 days". */
    private fun age(ms: Long): String {
        val days = ((System.currentTimeMillis() - ms) / 86_400_000L).coerceAtLeast(0)
        if (days < 60) return s.daysOld(days)
        val months = days / 30
        return if (months < 24) s.monthsOld(months) else s.yearsMonths(months / 12, months % 12)
    }

    private fun country(iso: String): String =
        Countries.byIso(iso.uppercase(Locale.ROOT))?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: iso.uppercase(Locale.ROOT)

    private fun language(tag: String): String =
        Locale.forLanguageTag(tag).getDisplayLanguage(s.locale).takeIf { it.isNotBlank() && it != tag } ?: tag

    /** TikTok's verification text, or "yes" when it only says the badge is there. */
    private fun verified(): String? =
        text("getCustomVerify") ?: text("getEnterpriseVerifyReason")
            ?: s.yes.takeIf { ((call("getVerificationType") as? Int) ?: 0) > 0 }

    /** Dev builds: every simple getter of this User with a value, to see what TikTok sends. */
    private fun dump() {
        val skip = Regex("(?i)token|phone|email|password|secret")
        val values = user.javaClass.methods
            .filter { it.parameterTypes.isEmpty() && (it.name.startsWith("get") || it.name.startsWith("is")) && !skip.containsMatchIn(it.name) }
            .filter { it.returnType.isPrimitive || it.returnType == String::class.java || Number::class.java.isAssignableFrom(it.returnType) || it.returnType == java.lang.Boolean::class.java }
            .mapNotNull { m -> runCatching { m.invoke(user) }.getOrNull()?.takeIf { v -> v != 0 && v != 0L && v != false && v != "" && v != 0.0 }?.let { "${m.name}=$it" } }
            .sorted()
        Diary.i("profileinfo", "${values.size} values: ${values.joinToString(", ")}")
    }

    companion object {
        fun show(activity: Activity, user: Any) {
            activity.runOnUiThread {
                runCatching { ProfileInfoSheet(activity, user).show() }.onFailure { Diary.e("profileinfo", "could not show", it) }
            }
        }
    }
}
