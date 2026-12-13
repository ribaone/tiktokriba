package app.riba.feature

import app.riba.core.Env
import app.riba.feature.account.GoogleSignIn
import app.riba.feature.ads.SponsorBlock
import app.riba.feature.ads.AdWordList
import app.riba.feature.alias.PackageAlias
import app.riba.feature.entry.ProfileMenuEntry
import app.riba.feature.entry.SettingsEntry
import app.riba.feature.chat.GameScore
import app.riba.feature.chat.KeepDeleted
import app.riba.feature.details.SharePanel
import app.riba.feature.feed.AvatarProfile
import app.riba.feature.flags.AbFlags
import app.riba.feature.server.NameMarks
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.RibaAccount
import app.riba.feature.server.News
import app.riba.feature.server.Updates
import app.riba.feature.feed.FeedFilter
import app.riba.feature.feed.HideFrom
import app.riba.feature.feed.InstantPause
import app.riba.feature.feed.VideoStats
import app.riba.feature.profile.OwnProfile
import app.riba.feature.profile.ProfileGrid
import app.riba.feature.ui.AvatarShapes
import app.riba.feature.ui.AppIcon
import app.riba.feature.ui.Loaders
import app.riba.feature.ui.Splash
import app.riba.ui.Pick
import app.riba.feature.ghost.Ghost
import app.riba.feature.feed.MaxQuality
import app.riba.feature.feed.SeekEverywhere
import app.riba.feature.feed.SplashAds
import app.riba.feature.region.RegionSpoof
import app.riba.feature.save.AvatarSave
import app.riba.feature.save.MusicSave
import app.riba.feature.save.SaveMenu
import app.riba.feature.save.StickerSave
import app.riba.feature.links.CleanLinks
import app.riba.feature.lang.LangEngine
import app.riba.feature.music.SoundSeek
import app.riba.feature.links.ExternalBrowser
import app.riba.feature.streak.AutoStreak
import app.riba.feature.text.CommentCounts
import app.riba.feature.text.CopyDescription
import app.riba.feature.text.ExactDates
import app.riba.feature.text.Subtitles
import app.riba.feature.upload.UploadQuality
import app.riba.feature.text.ProfileCopy
import app.riba.feature.text.Timecodes
import app.riba.feature.text.TypingAnim
import app.riba.feature.system.AllowCapture
import app.riba.feature.system.ShareOrderFix
import app.riba.feature.system.CrashReport
import app.riba.feature.system.DeviceIdentity
import app.riba.feature.system.NoTelemetry
import app.riba.feature.theme.NavBar
import app.riba.feature.theme.Shapes
import app.riba.feature.theme.SheetHandle
import app.riba.feature.theme.M3Switch
import app.riba.feature.theme.InboxChips
import app.riba.feature.theme.TopBar
import app.riba.feature.theme.ThemeEngine
import app.riba.feature.ui.CleanUi
import app.riba.feature.ui.CustomFont
import app.riba.feature.ui.NoBreaks
import app.riba.testtools.TestTools

/**
 * A feature is one thing the mod does. It installs its hooks once per process
 * and decides for itself whether it has anything to do there.
 */
interface Feature {
    /** Short stable id, used in the diary. */
    val id: String

    /** Whether this feature runs in the given process at all. */
    fun wants(env: Env): Boolean = true

    /**
     * Whether TikTok must not run without this feature (with the kill switch on).
     * True for anything whose absence would quietly expose the user, such as a
     * chosen region that would not be applied.
     */
    fun required(env: Env): Boolean = false

    /** Installs the feature. Returns false if it could not do its job; true also when there is nothing to do. */
    fun install(env: Env): Boolean
}

/** Every feature, in the order they start. Adding one is adding a line here. */
internal val features: List<Feature> = listOf(
    // First: a pending "new device" reset deletes TikTok's data before anything reads it.
    DeviceIdentity,
    CrashReport,
    // Next: everything after it may already ask for TikTok's original names.
    PackageAlias,
    // Early: TikTok reads its flags from the first moments of its start.
    AbFlags,
    GoogleSignIn,
    // Early: TikTok keeps every text it has asked for.
    LangEngine,
    RegionSpoof,
    SettingsEntry,
    ThemeEngine,
    Shapes,
    SheetHandle,
    M3Switch,
    InboxChips,
    TopBar,
    NavBar,
    CustomFont,
    FeedFilter,
    SplashAds,
    MaxQuality,
    SeekEverywhere,
    InstantPause,
    SoundSeek,
    SaveMenu,
    SharePanel,
    ShareOrderFix,
    StickerSave,
    AvatarSave,
    MusicSave,
    CopyDescription,
    Subtitles,
    HideFrom,
    SponsorBlock,
    AdWordList,
    TypingAnim,
    ExactDates,
    ProfileCopy,
    Timecodes,
    CommentCounts,
    UploadQuality,
    VideoStats,
    OwnProfile,
    ProfileGrid,
    AvatarShapes,
    Pick,
    Loaders,
    Splash,
    AppIcon,
    CleanLinks,
    ExternalBrowser,
    AllowCapture,
    CleanUi,
    NoBreaks,
    NoTelemetry,
    Ghost,
    KeepDeleted,
    GameScore,
    AutoStreak,
    AvatarProfile,
    RibaAccount,
    Updates,
    News,
    ProfileBadge,
    NameMarks,
    ProfileMenuEntry,
    // Off by default: request monitor, request builder, realtime, API list.
    TestTools,
)
