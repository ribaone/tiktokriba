package app.riba.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import org.apache.commons.compress.archivers.zip.ZipFile

/**
 * Anchors: TikTok classes and methods whose names the obfuscator changes every
 * release, found by what they are rather than what they are called, once, at
 * build time. The results go into assets/riba/target.properties as
 * `anchor.<name>=...`; a feature whose anchor was not found turns itself off.
 *
 * Each anchor is a small rule over the dex: what the class extends, which
 * real (unobfuscated) names it uses, which strings it returns.
 */
object Anchors {
    private const val AWEME = "Lcom/ss/android/ugc/aweme/feed/model/Aweme;"
    private const val CONTEXT = "Landroid/content/Context;"
    private const val BASE_SHARE_PACKAGE = "Lcom/ss/android/ugc/aweme/share/base/model/BaseSharePackage;"
    private const val SHARE_PACKAGE = "Lcom/ss/android/ugc/aweme/sharer/model/SharePackage;"
    private const val TUX_TEXT = "Lcom/bytedance/tux/input/TuxTextView;"
    private const val SMART_IMAGE = "Lcom/bytedance/lighten/loader/SmartImageView;"
    private const val STREAK_SOURCE = "Lcom/ss/android/ugc/aweme/im/streak/impl/datasource/StreakServerDataSource;"
    private const val STREAK_DATA = "Lcom/ss/android/ugc/aweme/im/streak/api/StreakData;"
    private const val LIST = "Ljava/util/List;"
    private const val MESSAGE_LIST_PROTOCOL = "Lcom/ss/android/ugc/aweme/im/messagelist/api/cell/IMMessageListProtocol;"
    private const val RECALL_CELL = "Lcom/ss/android/ugc/aweme/im/sdk/chat/ui/viewholder/RecallMessagePowerCell;"
    private const val MUSIC_PLAYER = "Lcom/ss/android/ugc/musicprovider/provider/MusicPlayer;"
    private const val MEDIA_PLAYER = "Landroid/media/MediaPlayer;"
    private const val IM_REQUEST_BODY = "Lcom/bytedance/im/core/proto/RequestBody;"
    private const val COMMENT_CELL = "Lcom/ss/android/ugc/aweme/commentv2/commentlist/powercell/BaseCommentCell;"
    private const val SETTINGS_MANAGER = "Lcom/bytedance/ies/abmock/SettingsManager;"
    private const val CONFIG_ITEM = "Lcom/bytedance/ies/abmock/ConfigItem;"
    private const val RELATION_LIKE = "Lcom/ss/android/ugc/profile/business/ur/platform/business/RelationLikeProtocol;"
    private const val WRAP_GRID = "Lcom/ss/android/ugc/aweme/views/WrapGridLayoutManager;"
    private const val BALL_SERVICE = "Lcom/bytedance/ies/dmt/ui/spi/DoubleColorBallAnimationViewExperimentService;"

    fun find(zip: ZipFile, dexes: List<String>, visit: (ClassDef) -> Unit = {}): Map<String, String> {
        val seekBars = mutableListOf<String>()
        var switch: String? = null
        var chip: String? = null
        var save: Pair<String, String>? = null
        var saveDef: ClassDef? = null
        val stickerSheets = mutableListOf<ClassDef>()
        var streakStore: Pair<String, String>? = null
        val richTexts = mutableListOf<String>()
        val timeFormats = linkedSetOf<String>()
        val imHandlers = mutableListOf<String>()
        var recallProtocol: String? = null
        var recallDef: ClassDef? = null
        var player: String? = null
        var playerVideo: String? = null
        var fontLoader: String? = null
        var musicPlayer: ClassDef? = null
        var storyRing: String? = null
        val feedTouches = mutableListOf<String>()
        val profileColumns = linkedSetOf<String>()
        val loaderBalls = mutableListOf<String>()
        var countFormat: String? = null
        var flagReader: String? = null
        var shareOrder: String? = null
        val flagRegistries = mutableListOf<String>()
        var gameScore: String? = null
        var savePhoto: String? = null
        val implementsOf = HashMap<String, MutableList<String>>()
        val superOf = HashMap<String, String>()

        val dexFiles = dexes.map { name ->
            val bytes = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
            DexBackedDexFile(Opcodes.forDexVersion(Bootstrap.dexVersion(bytes)), bytes)
        }
        for (dex in dexFiles) {
            for (cls in dex.classes) {
                visit(cls)
                cls.superclass?.let { superOf[cls.type] = it }
                if (isSeekBar(cls)) seekBars += javaName(cls.type)
                if (switch == null && isSwitch(cls)) switch = javaName(cls.type)
                if (chip == null) inboxChip(cls)?.let { chip = "${javaName(cls.type)}#$it" }
                if (save == null) saveAction(cls)?.let { save = javaName(cls.type) to it; saveDef = cls }
                if (savePhoto == null) savePhotoAction(cls)?.let { savePhoto = "${javaName(cls.type)}#$it" }
                if (maybeStickerSheet(cls)) stickerSheets += cls
                if (streakStore == null) streakList(cls)?.let { streakStore = cls.type to it }
                if (isRichText(cls)) richTexts += javaName(cls.type)
                if (cls.type == COMMENT_CELL) timeFormats += timeFormatters(cls)
                if (isImHandler(cls)) imHandlers += javaName(cls.type)
                if (recallProtocol == null && isRecallProtocol(cls)) {
                    recallProtocol = javaName(cls.type)
                    recallDef = cls
                }
                if (player == null) currentPlayer(cls)?.let {
                    player = "${javaName(cls.type)}#$it"
                    playerVideo = playerVideo(cls)
                }
                if (fontLoader == null && isFontLoader(cls)) fontLoader = cls.type
                if (cls.type == MUSIC_PLAYER) musicPlayer = cls
                if (isFeedTouch(cls)) feedTouches += javaName(cls.type)
                profileColumns += profileColumns(cls)
                if (isLoaderBalls(cls)) loaderBalls += javaName(cls.type)
                if (countFormat == null && cls.type == RELATION_LIKE) countFormat = countFormatter(cls)
                if (storyRing == null && isStoryRing(cls)) storyRing = javaName(cls.type)
                if (cls.type == SETTINGS_MANAGER) flagReader = flagReader(cls)
                if (isFlagRegistry(cls)) flagRegistries += javaName(cls.type)
                if (shareOrder == null) shareOrder(cls)?.let { shareOrder = "${javaName(cls.type)}#$it" }
                if (gameScore == null && isGameScoreMethod(cls)) gameScore = cls.type
                for (i in cls.interfaces) implementsOf.getOrPut(i.toString()) { mutableListOf() } += cls.type
            }
        }
        // Needs every class's superclass first: the sheet's buttons are TuxTextView subclasses.
        val stickerSheet = stickerSheets.firstOrNull { cls ->
            cls.fields.count { f -> f.type != TUX_TEXT && extendsType(f.type, TUX_TEXT, superOf) } >= 2
        }
        // The store is a singleton some other class holds in a static field; needs the store's type first.
        val streakHolder = streakStore?.let { (store, _) ->
            dexFiles.firstNotNullOfOrNull { dex ->
                dex.classes.firstNotNullOfOrNull { cls -> cls.staticFields.firstOrNull { it.type == store }?.let { cls.type to it.name } }
            }
        }

        val found = linkedMapOf<String, String>()
        if (seekBars.isNotEmpty()) found["seekbar"] = seekBars.joinToString(",")
        switch?.let { found["switch"] = it }
        chip?.let { found["inbox.chip"] = it }
        stickerSheet?.let { found["sticker.sheet"] = javaName(it.type) }
        save?.let { (cls, click) ->
            found["save.class"] = cls
            found["save.click"] = click
        }
        savePhoto?.let { found["save.photo"] = it }
        if (richTexts.isNotEmpty()) found["richtext"] = richTexts.joinToString(",")
        if (timeFormats.isNotEmpty()) found["time.format"] = timeFormats.joinToString(",")
        // The base handler and its abstract subclasses that override the send.
        if (imHandlers.isNotEmpty()) found["im.handler"] = imHandlers.joinToString(",")
        recallProtocol?.let { found["im.recall"] = it }
        // The chat's check "this protocol shows messages of these types": the
        // implementer of the protocols' check interface (getMsgHandlerCheck(), a real
        // name) that holds the types as an int[].
        recallDef?.methods?.firstOrNull { it.name == "getMsgHandlerCheck" }?.returnType?.let { check ->
            implementsOf[check].orEmpty().firstOrNull { type ->
                dexFiles.firstNotNullOfOrNull { dex -> dex.classes.firstOrNull { it.type == type } }?.instanceFields?.any { it.type == "[I" } == true
            }?.let { found["im.typecheck"] = javaName(it) }
        }
        player?.let { found["player.current"] = it }
        playerVideo?.let { found["player.video"] = it }
        storyRing?.let { found["story.ring"] = it }
        if (feedTouches.isNotEmpty()) found["feed.touch"] = feedTouches.joinToString(",")
        if (profileColumns.isNotEmpty()) found["profile.columns"] = profileColumns.joinToString(",")
        if (loaderBalls.isNotEmpty()) found["loader.balls"] = loaderBalls.joinToString(",")
        countFormat?.let { found["count.format"] = it }
        flagReader?.let { found["flags.read"] = it }
        if (flagRegistries.isNotEmpty()) found["flags.registry"] = flagRegistries.joinToString(",")
        shareOrder?.let { found["share.order"] = it }
        // The abstract bridge method names itself; its one subclass does the work.
        gameScore?.let { base -> superOf.entries.firstOrNull { it.value == base }?.let { found["game.score"] = javaName(it.key) } }
        musicPlayer?.let { mp -> musicPlayerAnchor(mp, implementsOf)?.let { found["music.player"] = it } }
        fontLoader?.let { loader -> implementsOf[loader]?.takeIf { it.isNotEmpty() }?.let { found["font.loader"] = it.joinToString(",") { javaName(it) } } }
        // The share / long-press panel's adapter: setData(List) over the panel's actions,
        // the interface the save action implements (the one with key()).
        val actionTypes = saveDef?.interfaces?.map { it.toString() }.orEmpty().toSet()
        if (actionTypes.isNotEmpty()) {
            val adapters = dexFiles.flatMap { dex ->
                dex.classes.filter { cls ->
                    cls.methods.any { it.name == "setData" && it.parameterTypes.map(CharSequence::toString) == listOf(LIST) } &&
                        cls.fields.any { it.type == "Ljava/lang/String;" } &&
                        cls.methods.any { m -> instructions(m).any { insn -> ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type in actionTypes } }
                }.map { javaName(it.type) }
            }
            if (adapters.isNotEmpty()) found["share.adapter"] = adapters.joinToString(",")
        }
        if (streakStore != null && streakHolder != null) {
            found["streak.store"] = "${javaName(streakHolder.first)}#${streakHolder.second}"
            found["streak.list"] = streakStore!!.second
        }
        for (wanted in listOf("seekbar", "inbox.chip", "save.class", "save.photo", "sticker.sheet", "streak.store", "richtext", "time.format", "im.handler", "im.recall", "im.typecheck", "share.adapter", "player.current", "player.video", "font.loader", "music.player", "story.ring", "flags.read", "flags.registry", "share.order", "game.score", "feed.touch", "profile.columns", "loader.balls", "count.format")) {
            if (wanted !in found) Say.info("warning: anchor '$wanted' not found; its feature will be off")
        }
        found.forEach { (k, v) -> Say.info("anchor $k = $v") }
        return found
    }

    /**
     * The feed's touch listeners: an onTouch that tells taps from double taps itself
     * (getDoubleTapTimeout), from the last press and release it keeps.
     */
    private fun isFeedTouch(cls: ClassDef): Boolean =
        cls.instanceFields.count { it.type == "Landroid/view/MotionEvent;" } >= 2 &&
            cls.methods.any { m -> m.name == "onTouch" && calls(m) { it.definingClass == "Landroid/view/ViewConfiguration;" && it.name == "getDoubleTapTimeout" } }

    /**
     * The sheet a tapped sticker opens: a LinearLayout showing the sticker
     * (SmartImageView) with TUX buttons (Share, Save), that talks to the IM sticker
     * store. Its buttons are checked once every class's superclass is known.
     */
    private fun maybeStickerSheet(cls: ClassDef): Boolean =
        cls.superclass == "Landroid/widget/LinearLayout;" &&
            cls.fields.any { it.type == SMART_IMAGE } &&
            cls.methods.any { m -> calls(m) { it.name == "getImStickerStoreService" } }

    /**
     * TikTok's streak store: the one object that owns StreakServerDataSource and
     * reads every streak the IM database knows, as List<StreakData>, for the
     * kinds of chat it is given. Returns the name of that read.
     */
    private fun streakList(cls: ClassDef): String? {
        if (cls.instanceFields.none { it.type == STREAK_SOURCE }) return null
        return cls.methods.firstOrNull { m ->
            !isStatic(m) && m.parameterTypes == listOf(LIST) && m.returnType == LIST && genericSignature(m).contains("Ljava/util/List<$STREAK_DATA>")
        }?.name
    }

    /** A method's generic signature as one string, or "" without one. */
    private fun genericSignature(m: Method): String =
        m.annotations.firstOrNull { it.type == "Ldalvik/annotation/Signature;" }?.elements
            ?.firstOrNull { it.name == "value" }?.value
            ?.let { v -> (v as? ArrayEncodedValue)?.value?.joinToString("") { (it as? StringEncodedValue)?.value.orEmpty() } }
            .orEmpty()

    private fun isStatic(m: Method) = m.accessFlags and AccessFlags.STATIC.value != 0

    private fun extendsType(type: String, base: String, superOf: Map<String, String>): Boolean {
        var t: String? = type
        repeat(8) {
            if (t == base) return true
            t = superOf[t ?: return false]
        }
        return false
    }

    /**
     * The view TikTok draws post descriptions with: a plain View (not a TextView)
     * that draws a ready text Layout, setTextLayout(Layout), can fling-scroll
     * (setEnableFlingScroll) and handles long presses itself.
     */
    private fun isRichText(cls: ClassDef): Boolean =
        cls.superclass == "Landroid/view/View;" &&
            cls.methods.any { it.name == "setTextLayout" && it.parameterTypes == listOf("Landroid/text/Layout;") } &&
            cls.methods.any { it.name == "setEnableFlingScroll" && it.parameterTypes == listOf("Z") } &&
            cls.methods.any { it.name == "performLongClick" && it.parameterTypes.isEmpty() }

    /**
     * TikTok's time formatters ("5 min", "1 d" ago): the static (long[, Context])
     * -> String methods the comment cell hands a comment's time to.
     */
    private fun timeFormatters(cls: ClassDef): List<String> =
        cls.methods.flatMap { m ->
            instructions(m).mapNotNull { insn ->
                if (insn.opcode != Opcode.INVOKE_STATIC && insn.opcode != Opcode.INVOKE_STATIC_RANGE) return@mapNotNull null
                val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
                val params = ref.parameterTypes.map { it.toString() }
                val shape = params == listOf("J") || params == listOf("J", CONTEXT)
                if (shape && ref.returnType == "Ljava/lang/String;" && ref.definingClass.startsWith("LX/")) {
                    "${javaName(ref.definingClass)}#${ref.name}"
                } else {
                    null
                }
            }
        }.distinct()

    /**
     * The IM SDK's request handler base classes: abstract, and every IM request
     * leaves through their (int command, RequestBody, ...) -> long.
     */
    private fun isImHandler(cls: ClassDef): Boolean =
        cls.accessFlags and AccessFlags.ABSTRACT.value != 0 &&
            cls.accessFlags and AccessFlags.INTERFACE.value == 0 &&
            cls.methods.any { m -> m.returnType == "J" && m.parameterTypes.size >= 2 && m.parameterTypes[0].toString() == "I" && m.parameterTypes[1].toString() == IM_REQUEST_BODY }

    /**
     * The story ring around avatars: a layout that draws the ring and, while a
     * story is there, takes taps itself to open it (setRingWidth,
     * getDesiredRingPadding, getDesiredRingWidth and onInterceptTouchEvent are real names).
     */
    private fun isStoryRing(cls: ClassDef): Boolean {
        val names = cls.methods.map { it.name }.toSet()
        return names.containsAll(listOf("setRingWidth", "getDesiredRingPadding", "getDesiredRingWidth", "onInterceptTouchEvent"))
    }

    /**
     * The chat's "message unsent" row: the message list protocol (a real
     * interface) whose cell is RecallMessagePowerCell.
     */
    private fun isRecallProtocol(cls: ClassDef): Boolean =
        cls.interfaces.any { it.toString() == MESSAGE_LIST_PROTOCOL } &&
            cls.methods.any { m ->
                instructions(m).any { it.opcode == Opcode.CONST_CLASS && ((it as ReferenceInstruction).reference as? TypeReference)?.type == RECALL_CELL }
            }

    /**
     * The feed's player manager: seek(float percent), getDuration(),
     * getCurrentPosition() (real names), and a static no-argument method that
     * hands out the one playing now, typed as one of the class's own interfaces.
     * Returns that method's name.
     */
    private fun currentPlayer(cls: ClassDef): String? {
        val names = cls.methods.map { it.name }.toSet()
        if (!names.containsAll(listOf("seek", "getDuration", "getCurrentPosition"))) return null
        if (cls.methods.none { it.name == "seek" && it.parameterTypes.map(CharSequence::toString) == listOf("F") }) return null
        val own = cls.interfaces.map { it.toString() }.toSet()
        return cls.methods.firstOrNull { m ->
            m.accessFlags and AccessFlags.STATIC.value != 0 && m.parameterTypes.isEmpty() && m.returnType in own
        }?.name
    }

    /** The player's question "which video is this": takes nothing, answers with its Video.getSourceId() (the post's id). */
    private fun playerVideo(cls: ClassDef): String? = cls.virtualMethods.singleOrNull { m ->
        m.parameterTypes.isEmpty() && m.returnType == "Ljava/lang/String;" && calls(m) { it.name == "getSourceId" }
    }?.name

    /**
     * TikTok's font loader interface: init(Context) and isInitialized() (real
     * names) and a (FontVariationAxis[], int, boolean) -> Typeface that makes its
     * text font at the weight asked for.
     */
    private fun isFontLoader(cls: ClassDef): Boolean =
        cls.accessFlags and AccessFlags.INTERFACE.value != 0 &&
            cls.methods.any { it.name == "init" && it.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT) } &&
            cls.methods.any { it.name == "isInitialized" } &&
            cls.methods.any { m ->
                m.returnType == "Landroid/graphics/Typeface;" &&
                    m.parameterTypes.map(CharSequence::toString).firstOrNull() == "[Landroid/graphics/fonts/FontVariationAxis;"
            }

    /**
     * TikTok's sound player interface, read off MusicPlayer (real name), which
     * plays through android.media.MediaPlayer: which of its methods gives the
     * position (calls getCurrentPosition), the length (getDuration), seeks
     * (seekTo) and starts playing ((String, String, x) on the interface).
     * "position,length,seek,play|Implementer,Implementer,...".
     */
    private fun musicPlayerAnchor(cls: ClassDef, implementsOf: Map<String, List<String>>): String? {
        fun callsMedia(name: String) = cls.methods.firstOrNull { m ->
            m.accessFlags and AccessFlags.STATIC.value == 0 &&
                calls(m) { it.definingClass == MEDIA_PLAYER && it.name == name }
        }?.name
        val position = cls.methods.firstOrNull { m -> m.returnType == "I" && m.parameterTypes.isEmpty() && calls(m) { it.definingClass == MEDIA_PLAYER && it.name == "getCurrentPosition" } }?.name ?: return null
        val length = cls.methods.firstOrNull { m -> m.returnType == "I" && m.parameterTypes.isEmpty() && calls(m) { it.definingClass == MEDIA_PLAYER && it.name == "getDuration" } }?.name ?: return null
        val seek = cls.methods.firstOrNull { m -> m.parameterTypes.firstOrNull()?.toString() == "I" && calls(m) { it.definingClass == MEDIA_PLAYER && it.name == "seekTo" } }?.name
            ?: callsMedia("seekTo") ?: return null
        // The interface that declares those three is the player interface.
        val iface = cls.interfaces.map { it.toString() }.firstOrNull { i -> implementsOf[i]?.contains(cls.type) == true && i.startsWith("LX/") } ?: return null
        val play = cls.methods.firstOrNull { m ->
            m.parameterTypes.size == 3 && m.parameterTypes[0].toString() == "Ljava/lang/String;" && m.parameterTypes[1].toString() == "Ljava/lang/String;" && m.returnType == "V"
        }?.name ?: "-"
        val players = implementsOf[iface].orEmpty().map { javaName(it) }
        return "$position,$length,$seek,$play|" + players.joinToString(",")
    }

    /**
     * The one class every flag read passes through: SettingsManager's typed
     * statics (a real name) ask it with (String key, Object default, Class, loader)
     * -> Object, and the experiment reader asks it with a longer variant of the
     * same method. Returns that class.
     */
    private fun flagReader(cls: ClassDef): String? =
        cls.methods.firstNotNullOfOrNull { m ->
            instructions(m).firstNotNullOfOrNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@firstNotNullOfOrNull null
                val params = ref.parameterTypes.map { it.toString() }
                val shape = params.size == 4 && params[0] == "Ljava/lang/String;" && params[1] == "Ljava/lang/Object;" && params[2] == "Ljava/lang/Class;"
                if (shape && ref.returnType == "Ljava/lang/Object;" && ref.definingClass.startsWith("LX/")) javaName(ref.definingClass) else null
            }
        }

    /**
     * TikTok's list of its flags: static Map<String, ConfigItem> fields
     * (ConfigItem is a real name, saying each flag's type, default and whether
     * it is an A/B experiment), filled by many `new ConfigItem` in the class.
     */
    private fun isFlagRegistry(cls: ClassDef): Boolean {
        if (cls.staticFields.none { it.type == "Ljava/util/Map;" }) return false
        var made = 0
        for (m in cls.methods) {
            for (insn in instructions(m)) {
                if (insn.opcode == Opcode.NEW_INSTANCE && ((insn as ReferenceInstruction).reference as? TypeReference)?.type == CONFIG_ITEM && ++made > 50) return true
            }
        }
        return false
    }

    /**
     * The share panel's reordering of its actions: a (List) -> List method that
     * moves "danmaku" after "save" and "captions" after "favorite" (the keys are
     * its strings). Returns that method's name.
     */
    private fun shareOrder(cls: ClassDef): String? =
        cls.methods.firstOrNull { m ->
            m.parameterTypes.map(CharSequence::toString) == listOf(LIST) && m.returnType == LIST &&
                returnsString(m, "danmaku") && returnsString(m, "save") && returnsString(m, "captions")
        }?.name

    /** The bridge method chat games send their score with: its constructor sets the name "sendGameScoreToFriend". */
    private fun isGameScoreMethod(cls: ClassDef): Boolean =
        cls.accessFlags and AccessFlags.ABSTRACT.value != 0 &&
            cls.methods.any { it.name == "<init>" && returnsString(it, "sendGameScoreToFriend") }

    /** The feed's seek bar: a LinearLayout with a setSeekBarShowType(int). */
    /**
     * AndroidX's SwitchCompat, renamed: a CompoundButton with the switch's own
     * methods (getThumbPosition, getTrackDrawable, getSwitchMinWidth keep their names).
     */
    private fun isSwitch(cls: ClassDef): Boolean {
        if (cls.superclass != "Landroid/widget/CompoundButton;") return false
        val names = cls.methods.map { it.name }.toSet()
        return "getThumbPosition" in names && "getTrackDrawable" in names && "getSwitchMinWidth" in names && "onDraw" in names
    }

    /**
     * A filter chip of the inbox ("Main", "Requests", "Unread"): a LinearLayout
     * that keeps its tab (getTab$awemenotice_release, a real Kotlin name) and a
     * (boolean selected) method that colours its text and puts a new
     * GradientDrawable behind it. Returns that method's name.
     */
    private fun inboxChip(cls: ClassDef): String? {
        if (cls.superclass != "Landroid/widget/LinearLayout;") return null
        if (cls.methods.none { it.name == "getTab\$awemenotice_release" }) return null
        return cls.methods.firstOrNull { m ->
            !isStatic(m) && m.parameterTypes.map(CharSequence::toString) == listOf("Z") && m.returnType == "V" &&
                instructions(m).any { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as? TypeReference)?.type == "Landroid/graphics/drawable/GradientDrawable;" }
        }?.name
    }

    private fun isSeekBar(cls: ClassDef): Boolean =
        cls.superclass == "Landroid/widget/LinearLayout;" &&
            cls.methods.any { it.name == "setSeekBarShowType" && it.parameterTypes == listOf("I") && it.returnType == "V" }

    /**
     * The share panel's "Save video": an action whose key() is "save", that holds
     * an Aweme and looks at its download settings (getDownloadGeneral). Returns
     * the name of the method a tap runs: (Context, BaseSharePackage)V, the one
     * that takes the package as a SharePackage.
     */
    private fun saveAction(cls: ClassDef): String? {
        val key = cls.methods.firstOrNull { it.name == "key" && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;" }
            ?: return null
        if (!returnsString(key, "save")) return null
        if (cls.fields.none { it.type == AWEME }) return null
        if (cls.methods.none { m -> calls(m) { it.name == "getDownloadGeneral" } }) return null
        return cls.methods.firstOrNull { m ->
            m.parameterTypes == listOf(CONTEXT, BASE_SHARE_PACKAGE) && m.returnType == "V" &&
                instructions(m).any { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.let { r -> r is TypeReference && r.type == SHARE_PACKAGE } }
        }?.name
    }

    /**
     * The photo posts' "Save photo": an action whose key() is "save_photo" and that
     * holds an Aweme. Returns the method a tap ends in: its only (Context, obfuscated)V.
     */
    private fun savePhotoAction(cls: ClassDef): String? {
        val key = cls.methods.firstOrNull { it.name == "key" && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;" } ?: return null
        if (!returnsString(key, "save_photo") || cls.fields.none { it.type == AWEME }) return null
        return cls.methods.singleOrNull { m ->
            !isStatic(m) && m.returnType == "V" && m.parameterTypes.size == 2 &&
                m.parameterTypes[0].toString() == CONTEXT && m.parameterTypes[1].toString().startsWith("LX/")
        }?.name
    }

    /**
     * How TikTok writes a profile's counts (12.3K): the static
     * (int, Number, String) -> CharSequence the like cell calls, as "Class#method".
     */
    private fun countFormatter(cls: ClassDef): String? = cls.methods.asSequence()
        .flatMap { instructions(it).asSequence() }
        .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .firstOrNull { it.returnType == "Ljava/lang/CharSequence;" && it.parameterTypes.map(Any::toString) == listOf("I", "Ljava/lang/Number;", "Ljava/lang/String;") }
        ?.let { "${javaName(it.definingClass)}#${it.name}" }

    /**
     * TikTok's loading balls: there are several copies of the view (feed,
     * profile, tools), each a View with onDraw and setProgressBarInfo (real
     * names); one also holds DoubleColorBallAnimationViewExperimentService.
     */
    private fun isLoaderBalls(cls: ClassDef): Boolean {
        if (cls.instanceFields.any { it.type == BALL_SERVICE }) return true
        if (cls.superclass != "Landroid/view/View;") return false
        val names = cls.methods.mapTo(HashSet()) { it.name }
        return "onDraw" in names && "setProgressBarInfo" in names
    }

    /**
     * A profile video list's number of columns: an own no-argument int method
     * whose answer goes straight into WrapGridLayoutManager (a real name), as
     * "Class#method".
     */
    private fun profileColumns(cls: ClassDef): List<String> {
        if (!cls.type.startsWith("Lcom/ss/android/ugc/profile/")) return emptyList()
        val found = linkedSetOf<String>()
        for (m in cls.methods) {
            val ins = instructions(m)
            for ((i, x) in ins.withIndex()) {
                val ref = (x as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.definingClass != WRAP_GRID || ref.name != "<init>") continue
                ins.subList(maxOf(0, i - 8), i).asReversed()
                    .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                    .firstOrNull { it.definingClass == cls.type && it.parameterTypes.isEmpty() && it.returnType == "I" }
                    ?.let { found += "${javaName(cls.type)}#${it.name}" }
            }
        }
        return found.toList()
    }

    private fun instructions(m: Method) = m.implementation?.instructions?.toList().orEmpty()

    private fun returnsString(m: Method, value: String) =
        instructions(m).any { it is ReferenceInstruction && (it.reference as? StringReference)?.string == value }

    private fun calls(m: Method, match: (MethodReference) -> Boolean) =
        instructions(m).any { it is ReferenceInstruction && (it.reference as? MethodReference)?.let(match) == true }

    private fun javaName(type: String) = type.removePrefix("L").removeSuffix(";").replace('/', '.')
}
