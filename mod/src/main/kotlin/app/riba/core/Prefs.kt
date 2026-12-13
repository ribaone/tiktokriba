package app.riba.core

import android.content.Context
import android.content.SharedPreferences

/**
 * The mod's settings. Read from TikTok's base context, not the Application:
 * TikTok routes the Application's own getSharedPreferences into its storage
 * layer, and the mod's settings have no business being in there.
 */
object Prefs {
    private lateinit var prefs: SharedPreferences
    private lateinit var flags: SharedPreferences
    private lateinit var counts: SharedPreferences

    fun init(base: Context) {
        prefs = base.getSharedPreferences("riba_settings", Context.MODE_PRIVATE)
        flags = base.getSharedPreferences("riba_flags", Context.MODE_PRIVATE)
        counts = base.getSharedPreferences("riba_comment_counts", Context.MODE_PRIVATE)
        countsSet = counts.all.isNotEmpty()
    }

    @Volatile private var countsSet = false

    /** Whether any comment has a number set: the count reads skip everything else otherwise. */
    val hasCommentCounts: Boolean get() = countsSet

    /** The number this phone shows for comment [cid]: kind 'd' likes, 'r' replies; null for the real one. */
    fun commentCount(kind: Char, cid: String): Long? =
        counts.getLong("$kind:$cid", -1).takeIf { it >= 0 }

    fun setCommentCount(kind: Char, cid: String, value: Long?) {
        counts.edit().apply { if (value == null) remove("$kind:$cid") else putLong("$kind:$cid", value) }.commit()
        countsSet = counts.all.isNotEmpty()
    }

    /** The country a fresh install presents: Belarus. */
    const val DEFAULT_REGION = "BY"

    /** ISO 3166 country code to present to TikTok, or "" to leave the phone's own. */
    var region: String
        get() = prefs.getString("region", DEFAULT_REGION) ?: DEFAULT_REGION
        set(value) {
            // commit, not apply: the next thing that usually happens is a restart.
            prefs.edit().putString("region", value).commit()
        }

    /** Drop advertisements from every feed. */
    var noAds: Boolean
        get() = bool("no_ads", true)
        set(value) = put("no_ads", value)

    var hideLive: Boolean
        get() = bool("hide_live", false)
        set(value) = put("hide_live", value)

    var hidePhotos: Boolean
        get() = bool("hide_photos", false)
        set(value) = put("hide_photos", value)

    var hideStories: Boolean
        get() = bool("hide_stories", false)
        set(value) = put("hide_stories", value)

    var hidePaid: Boolean
        get() = bool("hide_paid", false)
        set(value) = put("hide_paid", value)

    /** Posts whose description contains any of these (case-insensitive) are hidden. */
    var filterWords: List<String>
        get() = if (::prefs.isInitialized) prefs.getString("filter_words", "").orEmpty().split('\n').filter { it.isNotBlank() } else emptyList()
        set(value) {
            prefs.edit().putString("filter_words", value.joinToString("\n")).apply()
        }

    /** Posts with fewer likes than this are hidden; 0 = no limit. */
    var minLikes: Long
        get() = if (::prefs.isInitialized) prefs.getLong("min_likes", 0) else 0
        set(value) {
            prefs.edit().putLong("min_likes", value).apply()
        }

    /** Posts with fewer views than this are hidden; 0 = no limit. */
    var minViews: Long
        get() = if (::prefs.isInitialized) prefs.getLong("min_views", 0) else 0
        set(value) {
            prefs.edit().putLong("min_views", value).apply()
        }

    /** Posts published more than this many days ago are hidden; 0 = no limit. */
    var maxAgeDays: Int
        get() = if (::prefs.isInitialized) prefs.getInt("max_age_days", 0) else 0
        set(value) {
            prefs.edit().putInt("max_age_days", value).apply()
        }

    /** Hide posts TikTok marks as made with AI. */
    var hideAi: Boolean
        get() = bool("hide_ai", false)
        set(value) = put("hide_ai", value)

    /** Shortest and longest video the feed shows, in seconds; 0 = no limit. */
    var minSeconds: Int
        get() = if (::prefs.isInitialized) prefs.getInt("min_seconds", 0) else 0
        set(value) {
            prefs.edit().putInt("min_seconds", value).apply()
        }

    var maxSeconds: Int
        get() = if (::prefs.isInitialized) prefs.getInt("max_seconds", 0) else 0
        set(value) {
            prefs.edit().putInt("max_seconds", value).apply()
        }

    /** Description languages (codes): only these are shown, or these are hidden. */
    var filterLanguages: List<String>
        get() = lines("filter_languages")
        set(value) = putLines("filter_languages", value)

    var languagesOnly: Boolean
        get() = bool("languages_only", true)
        set(value) = put("languages_only", value)

    /** Countries posts come from (ISO codes): only these are shown, or these are hidden. */
    var filterCountries: List<String>
        get() = lines("filter_countries")
        set(value) = putLines("filter_countries", value)

    var countriesOnly: Boolean
        get() = bool("countries_only", false)
        set(value) = put("countries_only", value)

    /** Usernames (no @) whose posts are hidden. */
    var hiddenAuthors: List<String>
        get() = lines("hidden_authors")
        set(value) = putLines("hidden_authors", value)

    /** Sounds whose posts are hidden, each "id title". */
    var hiddenSounds: List<String>
        get() = lines("hidden_sounds")
        set(value) = putLines("hidden_sounds", value)

    /** A tap in the feed pauses at once; two taps don't like. */
    var noDoubleTap: Boolean
        get() = bool("no_double_tap", false)
        set(value) = put("no_double_tap", value)

    /** Two taps at the left or right edge of a video seek back or forward. */
    var edgeSeek: Boolean
        get() = bool("edge_seek", false)
        set(value) = put("edge_seek", value)

    /** How far one double tap at an edge seeks. */
    var edgeSeekSeconds: Int
        get() = if (::prefs.isInitialized) prefs.getInt("edge_seek_seconds", 10) else 10
        set(value) {
            prefs.edit().putInt("edge_seek_seconds", value).apply()
        }

    /** The loading dots: "tiktok", "shapes", "dots" or "image" (LoaderArt.Style). */
    var loaderStyle: String
        get() = str("loader_style", "tiktok")
        set(value) = putStr("loader_style", value)

    /** How a picture loader moves (LoaderArt.Motion). */
    var loaderMotion: String
        get() = str("loader_motion", "spin")
        set(value) = putStr("loader_motion", value)

    /** Loader size, percent of TikTok's. */
    var loaderSize: Int
        get() = int("loader_size", 100)
        set(value) = putInt("loader_size", value)

    /** Loader speed, percent. */
    var loaderSpeed: Int
        get() = int("loader_speed", 100)
        set(value) = putInt("loader_speed", value)

    /** The start screen: "tiktok", "riba" or "image" (Splash.Kind). */
    var splash: String
        get() = str("splash", "tiktok")
        set(value) = putStr("splash", value)

    var splashBack: String
        get() = str("splash_back", "theme")
        set(value) = putStr("splash_back", value)

    var splashMotion: String
        get() = str("splash_motion", "pulse")
        set(value) = putStr("splash_motion", value)

    /** The start screen's picture, percent of the screen's width. */
    var splashSize: Int
        get() = int("splash_size", 40)
        set(value) = putInt("splash_size", value)

    var splashMillis: Int
        get() = int("splash_ms", 900)
        set(value) = putInt("splash_ms", value)

    /** The shape avatars are drawn in (AvatarShapes.Shape key); "circle" is TikTok's. */
    var avatarShape: String
        get() = str("avatar_shape", "circle")
        set(value) = putStr("avatar_shape", value)

    /** Columns of a profile's video grid; 3 is TikTok's. */
    var profileColumns: Int
        get() = int("profile_columns", 3)
        set(value) = putInt("profile_columns", value)

    /** Profile counts in full (1 234 567), not shortened (1.2M). */
    var exactCounts: Boolean
        get() = bool("exact_counts", false)
        set(value) = put("exact_counts", value)

    /** Other people's follower, following and like counts are hidden. */
    var hideCounts: Boolean
        get() = bool("hide_counts", false)
        set(value) = put("hide_counts", value)

    /** Adverts read out inside videos are skipped. */
    var sponsorBlock: Boolean
        get() = bool("sponsor_block", true)
        set(value) = put("sponsor_block", value)

    /**
     * Words in the subtitles that give an advert away: the server's list (the
     * built-in one until it came) with the person's own edits on top. The edits
     * are kept apart, as words added and words taken out, so a newer list from
     * the server keeps them.
     */
    var adWords: List<String>
        get() {
            if (!::prefs.isInitialized) return app.riba.feature.ads.AdWords.DEFAULTS
            adWordsFromOldList()
            return app.riba.feature.ads.AdWordList.shown(adWordsBase, lines("ad_words_added"), lines("ad_words_removed"))
        }
        set(value) {
            adWordsFromOldList()
            val base = adWordsBase
            putAdWordEdits(base, value)
        }

    /** The list the edits are on: the server's, or the built-in one until it came. */
    var adWordsBase: List<String>
        get() = if (::prefs.isInitialized && prefs.contains("ad_words_base")) lines("ad_words_base") else app.riba.feature.ads.AdWords.DEFAULTS
        // The edits are kept apart, so they stay on top of the new list as they are.
        set(value) = putLines("ad_words_base", value)

    /** When the server's list was saved there (ISO); null for the built-in list. */
    var adWordsVersion: String?
        get() = if (::prefs.isInitialized) prefs.getString("ad_words_version", null) else null
        set(value) {
            prefs.edit().putString("ad_words_version", value).apply()
        }

    /** The build that last took the list from the server: a new build takes it again. */
    var adWordsBuild: Int
        get() = if (::prefs.isInitialized) prefs.getInt("ad_words_build", 0) else 0
        set(value) {
            prefs.edit().putInt("ad_words_build", value).apply()
        }

    /** Whether the person added or took out words of their own. */
    val adWordsEdited: Boolean
        get() = ::prefs.isInitialized && (lines("ad_words_added").isNotEmpty() || lines("ad_words_removed").isNotEmpty())

    /** Drops the person's edits: the list is the server's again. */
    fun resetAdWords() {
        prefs.edit().remove("ad_words_added").remove("ad_words_removed").apply()
    }

    private fun putAdWordEdits(base: List<String>, wanted: List<String>) {
        val (added, removed) = app.riba.feature.ads.AdWordList.edits(base, wanted)
        putLines("ad_words_added", added)
        putLines("ad_words_removed", removed)
    }

    /** Before 0.2 the whole edited list was kept: what differs from the built-in one becomes the edits. */
    private fun adWordsFromOldList() {
        if (!prefs.contains("ad_words")) return
        val old = lines("ad_words")
        prefs.edit().remove("ad_words").apply()
        putAdWordEdits(app.riba.feature.ads.AdWords.DEFAULTS, old)
    }

    /** Own videos are uploaded less compressed. */
    var uploadQuality: Boolean
        get() = bool("upload_quality", false)
        set(value) = put("upload_quality", value)

    /** Show the seek bar on every video, not only on the ones TikTok chooses. */
    var seekEverywhere: Boolean
        get() = bool("seek_everywhere", true)
        set(value) = put("seek_everywhere", value)

    /** Feed videos play in the best encoding they come in. */
    var maxQuality: Boolean
        get() = bool("max_quality", true)
        set(value) = put("max_quality", value)

    /** How times are shown (TimeStyle.key); older builds' "exact dates" switch carries over. */
    var timeStyle: String
        get() = if (::prefs.isInitialized) prefs.getString("time_style", null) ?: (if (bool("exact_dates", true)) "exact" else "tiktok") else "exact"
        set(value) {
            prefs.edit().putString("time_style", value).apply()
        }

    /** No LIVE button at the top of the feed. */
    var hideLiveButton: Boolean
        get() = bool("hide_live_button", true)
        set(value) = put("hide_live_button", value)

    /** No Shop tabs. */
    var hideShop: Boolean
        get() = bool("hide_shop", true)
        set(value) = put("hide_shop", value)

    /** No "Interesting / Not interested" bar and feed surveys. */
    var hideSurveys: Boolean
        get() = bool("hide_surveys", true)
        set(value) = put("hide_surveys", value)

    /** No hint bubbles. */
    var hideHints: Boolean
        get() = bool("hide_hints", true)
        set(value) = put("hide_hints", value)

    /** Other people's name styles and avatar frames from the Riba server are drawn (your own always are). */
    var othersStyles: Boolean
        get() = bool("riba_others_styles", true)
        set(value) = put("riba_others_styles", value)

    /** Styled names move (flow, shine, pulse, rainbow); off, they are drawn still. */
    var styleMotion: Boolean
        get() = bool("riba_style_motion", true)
        set(value) = put("riba_style_motion", value)

    /** No screen-time and "take a break" reminders in the feed. */
    var noBreaks: Boolean
        get() = bool("no_breaks", true)
        set(value) = put("no_breaks", value)

    /** Ghost mode, the master switch; each part below has its own. */
    var ghost: Boolean
        get() = bool("ghost", false)
        set(value) = put("ghost", value)

    var ghostOnline: Boolean
        get() = bool("ghost_online", true)
        set(value) = put("ghost_online", value)

    var ghostTyping: Boolean
        get() = bool("ghost_typing", true)
        set(value) = put("ghost_typing", value)

    var ghostRead: Boolean
        get() = bool("ghost_read", false)
        set(value) = put("ghost_read", value)

    var ghostProfile: Boolean
        get() = bool("ghost_profile", true)
        set(value) = put("ghost_profile", value)

    var ghostStory: Boolean
        get() = bool("ghost_story", true)
        set(value) = put("ghost_story", value)

    var ghostLive: Boolean
        get() = bool("ghost_live", false)
        set(value) = put("ghost_live", value)

    /** Messages the other person unsends stay readable, faded. */
    var keepDeleted: Boolean
        get() = bool("keep_deleted", false)
        set(value) = put("keep_deleted", value)

    /**
     * The score chat games send instead of the real one; 0 sends the real one.
     * Any whole number: the server keeps it in fewer bits, so a big one comes out negative.
     */
    var gameScore: Long
        get() = if (::prefs.isInitialized) {
            prefs.getString("game_score_any", null)?.toLongOrNull() ?: runCatching { prefs.getInt("game_score", 0).toLong() }.getOrDefault(0L)
        } else 0L
        set(value) {
            prefs.edit().putString("game_score_any", value.toString()).remove("game_score").apply()
        }

    /** How visible a kept unsent message is, 0..1. */
    var deletedAlpha: Float
        get() = if (::prefs.isInitialized) prefs.getFloat("deleted_alpha", 0.45f) else 0.45f
        set(value) {
            prefs.edit().putFloat("deleted_alpha", value).apply()
        }

    /**
     * What TikTok may report, each on its own; off keeps it on the phone.
     * Older builds had one "don't send" switch plus parts: their choice carries over.
     */
    var sendAppLog: Boolean
        get() = bool("send_applog", !legacyBlocked("telemetry_applog"))
        set(value) = put("send_applog", value)

    var sendAppsFlyer: Boolean
        get() = bool("send_appsflyer", !legacyBlocked("telemetry_appsflyer"))
        set(value) = put("send_appsflyer", value)

    var sendFirebase: Boolean
        get() = bool("send_firebase", !legacyBlocked("telemetry_firebase"))
        set(value) = put("send_firebase", value)

    private fun legacyBlocked(part: String) = bool("no_telemetry", false) && bool(part, true)

    /** The theme: "tiktok" (TikTok's own look, its colours changeable) or "material3". */
    var theme: String
        get() = if (::prefs.isInitialized) prefs.getString("theme", "tiktok") ?: "tiktok" else "tiktok"
        set(value) {
            prefs.edit().putString("theme", value).commit()
        }

    /**
     * Colours the user set for [theme], role to RGB. The accent chosen before
     * themes existed is the TikTok theme's accent.
     */
    fun themeColors(theme: String): Map<String, Int> {
        if (!::prefs.isInitialized) return emptyMap()
        val text = prefs.getString("theme_colors_$theme", null)
        if (text == null) {
            val old = prefs.getInt("accent", 0)
            return if (theme == "tiktok" && old != 0) mapOf("accent" to old) else emptyMap()
        }
        return text.split(';').mapNotNull { part ->
            val (k, v) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            v.toIntOrNull(16)?.let { k to (it and 0xFFFFFF) }
        }.toMap()
    }

    fun setThemeColors(theme: String, colors: Map<String, Int>) {
        prefs.edit()
            .putString("theme_colors_$theme", colors.entries.joinToString(";") { "${it.key}=%06X".format(it.value and 0xFFFFFF) })
            .remove("accent")
            .commit()
    }

    /** Material 3: take the colours from the wallpaper (Android 12+), not from a chosen colour. */
    var m3Wallpaper: Boolean
        get() = bool("m3_wallpaper", android.os.Build.VERSION.SDK_INT >= 31)
        set(value) = put("m3_wallpaper", value)

    /** Material 3 palette style: tonal, vibrant, expressive, fidelity, monochrome. */
    var m3Style: String
        get() = if (::prefs.isInitialized) prefs.getString("m3_style", "tonal") ?: "tonal" else "tonal"
        set(value) {
            prefs.edit().putString("m3_style", value).commit()
        }

    /** Material 3: Material's font (Google Sans or Roboto) while TikTok's own font is chosen. */
    var m3Font: Boolean
        get() = bool("m3_font", true)
        set(value) = put("m3_font", value)

    /** Material 3: the navigation bar floats over the page as a rounded panel. */
    var m3Floating: Boolean
        get() = bool("m3_floating", false)
        set(value) = put("m3_floating", value)

    /** Material 3: pure black backgrounds in dark mode. */
    var m3Black: Boolean
        get() = bool("m3_black", false)
        set(value) = put("m3_black", value)

    /** Times in comments take the video there. */
    var timecodes: Boolean
        get() = bool("timecodes", true)
        set(value) = put("timecodes", value)

    /**
     * A/B experiments the user set by hand (AbFlags), flag name to its value, kept in
     * their own file. Take effect from the next start.
     */
    val flagOverrides: Map<String, Any>
        get() = if (::flags.isInitialized) flags.all.filterValues { it != null }.mapValues { it.value!! } else emptyMap()

    /** Sets a flag (yes/no, a number or text), or with null gives it back to TikTok. */
    fun setFlag(key: String, value: Any?) = setFlags(mapOf(key to value))

    fun setFlags(values: Map<String, Any?>) {
        val edit = flags.edit()
        for ((key, value) in values) {
            when (value) {
                null -> edit.remove(key)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                else -> edit.putString(key, value.toString())
            }
        }
        edit.commit()
        startCountingCrashes()
    }

    fun clearFlags() {
        flags.edit().clear().commit()
        counts.edit().clear().commit()
    }

    /** The recommended preset of A/B flags (Presets.RECOMMENDED), on by default; hand-set flags win over it. */
    var recommendedPreset: Boolean
        get() = bool("recommended_preset", true)
        set(value) {
            prefs.edit().putBoolean("recommended_preset", value).commit()
            startCountingCrashes()
        }

    /** Whether the preset and hand-set flags are applied; crashes in a row switch this off. */
    var flagsOn: Boolean
        get() = bool("flags_on", true)
        set(value) {
            prefs.edit().putBoolean("flags_on", value).commit()
            if (value) startCountingCrashes()
        }

    /** Crashes from before the latest change don't count. */
    private fun startCountingCrashes() {
        prefs.edit().putLong("experiments_since", System.currentTimeMillis()).putInt("experiment_crashes", 0).putBoolean("experiment_survived", true).commit()
    }

    /** Crashes in a row with hand-set A/B flags. */
    var experimentCrashes: Int
        get() = if (::prefs.isInitialized) prefs.getInt("experiment_crashes", 0) else 0
        set(value) {
            prefs.edit().putInt("experiment_crashes", value).commit()
        }

    /** When the switch was turned on, and when TikTok's exits were last looked at (ms). */
    val experimentsSince: Long
        get() = if (::prefs.isInitialized) prefs.getLong("experiments_since", 0) else 0

    var experimentsChecked: Long
        get() = if (::prefs.isInitialized) prefs.getLong("experiments_checked", 0) else 0
        set(value) {
            prefs.edit().putLong("experiments_checked", value).commit()
        }

    /** Before Android 11: whether the last start with the switch on kept a screen open long enough. */
    var experimentSurvived: Boolean
        get() = bool("experiment_survived", true)
        set(value) {
            prefs.edit().putBoolean("experiment_survived", value).commit()
        }

    /** Whether TikTok gets the mod's Android ID and DRM id. */
    var spoofIds: Boolean
        get() = bool("spoof_ids", false)
        set(value) {
            prefs.edit().putBoolean("spoof_ids", value).commit()
        }

    var androidId: String
        get() = if (::prefs.isInitialized) prefs.getString("android_id", "").orEmpty() else ""
        set(value) {
            prefs.edit().putString("android_id", value).commit()
        }

    var drmId: String
        get() = if (::prefs.isInitialized) prefs.getString("drm_id", "").orEmpty() else ""
        set(value) {
            prefs.edit().putString("drm_id", value).commit()
        }

    /** TikTok's data is to be deleted on the next start (a new device). */
    var resetPending: Boolean
        get() = bool("reset_pending", false)
        set(value) {
            prefs.edit().putBoolean("reset_pending", value).commit()
        }

    /** When the newest crash already shown happened (ms); older ones are not shown again. */
    var lastCrashSeen: Long
        get() = if (::prefs.isInitialized) prefs.getLong("last_crash_seen", 0) else 0
        set(value) {
            prefs.edit().putLong("last_crash_seen", value).apply()
        }

    /** TikTok's text font: "tiktok", "system" or "file" (CustomFont). */
    var font: String
        get() = if (::prefs.isInitialized) prefs.getString("font", "tiktok") ?: "tiktok" else "tiktok"
        set(value) {
            prefs.edit().putString("font", value).commit()
        }

    /** The phone's font family chosen, when font is "family". */
    var fontName: String
        get() = if (::prefs.isInitialized) prefs.getString("font_name", "").orEmpty() else ""
        set(value) {
            prefs.edit().putString("font_name", value).commit()
        }

    /** The picked font file's name, for showing. */
    var fontFileName: String
        get() = if (::prefs.isInitialized) prefs.getString("font_file_name", "").orEmpty() else ""
        set(value) {
            prefs.edit().putString("font_file_name", value).commit()
        }

    /** A tap on an author's avatar in the feed opens the profile, also when the author has a story. */
    var avatarProfile: Boolean
        get() = bool("avatar_profile", true)
        set(value) = put("avatar_profile", value)

    /** A seek bar with time and length while TikTok plays a sound. */
    var soundSeek: Boolean
        get() = bool("sound_seek", true)
        set(value) = put("sound_seek", value)

    /** Share links without tracking parameters. */
    var cleanLinks: Boolean
        get() = bool("clean_links", true)
        set(value) = put("clean_links", value)

    /** Links to other sites open in the phone's browser, not TikTok's. */
    var externalBrowser: Boolean
        get() = bool("external_browser", true)
        set(value) = put("external_browser", value)

    /** Send the streak spark for the user when a streak needs it. */
    var autoStreak: Boolean
        get() = bool("auto_streak", false)
        set(value) = put("auto_streak", value)

    /** Chats (conversation ids) auto-streak leaves alone. */
    var streakExcluded: Set<String>
        get() = if (::prefs.isInitialized) prefs.getStringSet("streak_excluded", null)?.toSet().orEmpty() else emptySet()
        set(value) {
            prefs.edit().putStringSet("streak_excluded", HashSet(value)).apply()
        }

    /** Chats auto-streak already tried on [day] (yyyy-MM-dd). */
    fun streakTried(day: String): Set<String> =
        if (prefs.getString("streak_day", null) == day) prefs.getStringSet("streak_tried", null)?.toSet().orEmpty() else emptySet()

    fun markStreakTried(day: String, convId: String) {
        prefs.edit().putString("streak_day", day).putStringSet("streak_tried", HashSet(streakTried(day) + convId)).commit()
    }

    /** How many sends were started for a chat's streak on [day]. */
    fun streakAttempts(day: String, convId: String): Int {
        if (prefs.getString("streak_attempts_day", null) != day) return 0
        return prefs.getStringSet("streak_attempts", null).orEmpty()
            .firstOrNull { it.startsWith("$convId=") }?.substringAfter('=')?.toIntOrNull() ?: 0
    }

    fun markStreakAttempt(day: String, convId: String) {
        val n = streakAttempts(day, convId) + 1
        val others = if (prefs.getString("streak_attempts_day", null) == day)
            prefs.getStringSet("streak_attempts", null).orEmpty().filterNot { it.startsWith("$convId=") } else emptyList()
        prefs.edit().putString("streak_attempts_day", day).putStringSet("streak_attempts", HashSet(others + "$convId=$n")).commit()
    }

    /** The UTC day the mod last got [uid]'s daily fish, so it asks once a day. */
    fun fishDaily(uid: String): String = str("fish_daily_$uid", "")
    fun setFishDaily(uid: String, day: String) = putStr("fish_daily_$uid", day)

    /** The Riba API token for TikTok account [uid], or null. Kept per account: TikTok can switch accounts. */
    fun ribaToken(uid: String): String? = if (::prefs.isInitialized) prefs.getString("riba_token_$uid", null) else null

    fun setRibaToken(uid: String, token: String?) {
        prefs.edit().apply { if (token == null) remove("riba_token_$uid") else putString("riba_token_$uid", token) }.commit()
    }

    /**
     * When the mod may next try to sign TikTok account [uid] in to Riba with a
     * comment (ms since 1970), and how many tries in a row failed. Kept across
     * restarts, so a sign-in the server keeps refusing does not leave a comment
     * at every start.
     */
    fun ribaSignInAfter(uid: String): Long = if (::prefs.isInitialized) prefs.getLong("riba_signin_after_$uid", 0L) else 0L

    fun ribaSignInFails(uid: String): Int = if (::prefs.isInitialized) prefs.getInt("riba_signin_fails_$uid", 0) else 0

    fun setRibaSignIn(uid: String, after: Long, fails: Int) {
        prefs.edit().apply {
            if (fails == 0) remove("riba_signin_after_$uid").remove("riba_signin_fails_$uid")
            else putLong("riba_signin_after_$uid", after).putInt("riba_signin_fails_$uid", fails)
        }.commit()
    }

    /** Releases this phone already told the server it received. */
    var updatesReported: Set<String>
        get() = if (::prefs.isInitialized) prefs.getStringSet("updates_reported", null)?.toSet().orEmpty() else emptySet()
        set(value) {
            prefs.edit().putStringSet("updates_reported", HashSet(value)).apply()
        }

    /** How letters appear while typing (TypingAnim): a style's id, "off" for none. */
    var typingAnim: String
        get() = if (::prefs.isInitialized) prefs.getString("typing_anim", "off") ?: "off" else "off"
        set(value) {
            prefs.edit().putString("typing_anim", value).apply()
        }

    /** The user's own typing style, as TypingAnim.Style.encode writes it; empty for the default. */
    var typingCustom: String
        get() = if (::prefs.isInitialized) prefs.getString("typing_custom", "") ?: "" else ""
        set(value) {
            prefs.edit().putString("typing_custom", value).apply()
        }

    /**
     * Whether the first-run screen is still to be shown, in place of TikTok,
     * before any of TikTok's code runs: on a fresh install (nothing saved yet),
     * or when asked for from the menu.
     */
    val setupPending: Boolean
        get() = ::prefs.isInitialized && prefs.getBoolean("setup_pending", prefs.all.isEmpty())

    fun setSetupPending(value: Boolean) {
        prefs.edit().putBoolean("setup_pending", value).commit()
    }

    /** Sign in to the Riba server (it leaves a comment for a few seconds). Off: badges and marks are only read. */
    var ribaSignIn: Boolean
        get() = bool("riba_sign_in", true)
        set(value) = put("riba_sign_in", value)

    /** The id of the release the user skipped: it is not offered by itself again. */
    var skippedRelease: String?
        get() = if (::prefs.isInitialized) prefs.getString("skipped_release", null) else null
        set(value) = prefs.edit().putString("skipped_release", value).apply()

    /** Look for updates by itself (at start and every 10 minutes) and offer them. */
    var autoUpdates: Boolean
        get() = bool("auto_updates", true)
        set(value) = put("auto_updates", value)

    /** When the server last answered an update check, or 0. */
    var updatesCheckedAt: Long
        get() = if (::prefs.isInitialized) prefs.getLong("updates_checked_at", 0L) else 0L
        set(value) {
            prefs.edit().putLong("updates_checked_at", value).apply()
        }

    /** Your own profile shows the verified check (this phone only). */
    var ownVerified: Boolean
        get() = bool("own_verified", false)
        set(value) {
            prefs.edit().putBoolean("own_verified", value).commit()
        }

    /** A number your own profile shows instead of the real one: 'r' followers, 'g' following, 'l' likes; null for the real one. */
    fun ownCount(kind: Char): Long? =
        if (::prefs.isInitialized) prefs.getLong("own_count_$kind", -1L).takeIf { it >= 0 } else null

    /** Show the Riba account's news in a banner over TikTok. */
    var newsBanner: Boolean
        get() = bool("news_banner", true)
        set(value) = put("news_banner", value)

    /** When the newest notification account [uid] was shown in a banner came, as the server writes it. */
    fun newsShown(uid: String): String = prefs.getString("news_shown_$uid", null).orEmpty()

    fun setNewsShown(uid: String, at: String) = prefs.edit().putString("news_shown_$uid", at).apply()

    /** Install the installed language's new versions without asking. */
    var langAutoUpdate: Boolean
        get() = bool("lang_auto_update", false)
        set(value) = put("lang_auto_update", value)

    /** The version of catalog language [id] the user already decided about; only the last language's is kept. */
    fun langOffered(id: String): Int =
        prefs.getString("lang_offered", null)?.takeIf { it.startsWith("$id:") }?.substringAfter(':')?.toIntOrNull() ?: 0

    fun setLangOffered(id: String, version: Int) = prefs.edit().putString("lang_offered", "$id:$version").apply()

    fun setOwnCount(kind: Char, value: Long?) {
        prefs.edit().apply { if (value == null) remove("own_count_$kind") else putLong("own_count_$kind", value) }.commit()
    }

    private fun bool(key: String, default: Boolean) =
        if (::prefs.isInitialized) prefs.getBoolean(key, default) else default

    private fun lines(key: String): List<String> =
        if (::prefs.isInitialized) prefs.getString(key, "").orEmpty().split('\n').filter { it.isNotBlank() } else emptyList()

    private fun putLines(key: String, value: List<String>) {
        prefs.edit().putString(key, value.joinToString("\n")).apply()
    }

    private fun str(key: String, default: String) =
        if (::prefs.isInitialized) prefs.getString(key, default) ?: default else default

    private fun int(key: String, default: Int) =
        if (::prefs.isInitialized) prefs.getInt(key, default) else default

    private fun putStr(key: String, value: String) {
        prefs.edit().putString(key, value).commit()
    }

    private fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).commit()
    }

    private fun put(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun reset() {
        prefs.edit().clear().commit()
        flags.edit().clear().commit()
        counts.edit().clear().commit()
    }
}
