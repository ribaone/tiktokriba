package app.riba.feature.text

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.feature.save.Saver
import app.riba.hook.Hooks
import app.riba.ui.InputSheet
import app.riba.ui.Strings
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

/**
 * Long press on a comment: "Save photo", "Download sticker" and "Save voice" when it has them,
 * "Copy text" copies the words without TikTok's
 * "@author: " in front, and "Boost likes" and "Boost replies" set the numbers
 * this phone shows for it. Nothing is sent anywhere; others see the real ones.
 *
 * The long-press panel is TikTok's CommentLongPressFragment (real name). Its
 * actions come in through one (List)V method; each is an item of TikTok's
 * action class, made with (key, icon, label, Function0 onClick, config,
 * Function1), so two more of the same class go in, after "Copy".
 *
 * The numbers: a comment row reads them from the Comment's getters, which are
 * trivial and get inlined by ART, so hooking them does nothing. Instead, as a
 * row binds a comment (onBindItemView, real name), its diggCount,
 * replyCommentTotal and replyCount fields (real names) take the numbers set;
 * the real ones are kept to put back when the number is cleared.
 */
object CommentCounts : Feature {
    override val id = "counts"

    private const val PANEL = "com.ss.android.ugc.aweme.comment.longpresspanel.ui.CommentLongPressFragment"
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private const val CELL = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell"
    /**
     * Comment rows: top-level comments (CommentItemCell) and replies
     * (CommentSecondaryItemCell) call BaseCommentCell's bind directly, past the
     * bridge method RecyclerView goes through, so each one's own bind is hooked.
     */
    val CELLS = listOf(
        CELL,
        "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.CommentItemCell",
        "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.CommentSecondaryItemCell",
    )

    /** A row class's one-argument binds, bridge copies too: in some builds the real one is marked as a bridge. */
    fun binds(cls: Class<*>): List<Method> = cls.declaredMethods.filter { it.name == "onBindItemView" && it.parameterTypes.size == 1 }
    /** The comment list's view model and the page of comments it gets (real names). */
    private const val LIST_VM = "com.ss.android.ugc.aweme.commentv2.commentlist.viewmodel.CommentListAssemVM"
    private const val ITEM_LIST = "com.ss.android.ugc.aweme.comment.model.CommentItemList"

    /** The "View N replies" row under a comment (real name). */
    private const val MORE = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.CommentMoreItemCell"

    /** A Comment field the numbers go in: likes ('d') or replies ('r'). */
    private class Count(val field: java.lang.reflect.Field, val kind: Char)

    private var counts: List<Count> = emptyList()
    private lateinit var commentType: Class<*>

    /** The real numbers of comments whose fields were changed, to put back. */
    private val real = java.util.WeakHashMap<Any, MutableMap<java.lang.reflect.Field, Any>>()

    /** The "View N replies" rows' own total, as it was before the number set, to put back. */
    private val realTotals = java.util.WeakHashMap<Any, Pair<java.lang.reflect.Field, Long>>()

    private lateinit var cid: Method

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val comment = env.findClass(COMMENT)
        val panel = env.findClass(PANEL)
        if (comment == null || panel == null) {
            Diary.w(id, "comment model or long-press panel not found")
            return false
        }
        cid = comment.getMethod("getCid")
        commentType = comment
        counts = listOf("diggCount" to 'd', "replyCommentTotal" to 'r', "replyCount" to 'r').mapNotNull { (name, kind) ->
            runCatching { Count(comment.getDeclaredField(name).apply { isAccessible = true }, kind) }.getOrNull()
        }
        val binds = CELLS.mapNotNull(env::findClass).flatMap(::binds)
        val hooked = binds.count { bind ->
            Hooks.before(bind) { call ->
                if (!Prefs.hasCommentCounts && real.isEmpty()) return@before
                val item = call.args[0] ?: return@before
                val c = if (comment.isInstance(item)) item else app.riba.core.Reflect.fieldOfType(item, comment)?.get(item) ?: return@before
                runCatching { apply(c) }.onFailure { Diary.e(id, "could not set the numbers", it) }
            } != null
        }
        // A page of comments, before TikTok builds its rows from it: a comment
        // given replies here gets its "View N replies" row even if it had none.
        val itemList = env.findClass(ITEM_LIST)
        val items = itemList?.let { runCatching { it.getField("items") }.getOrNull() }
        env.findClass(LIST_VM)?.declaredMethods?.filter { m -> m.parameterTypes.any { it == itemList } }?.forEach { m ->
            Hooks.before(m) { call ->
                if (!Prefs.hasCommentCounts) return@before
                for (page in call.args) {
                    if (page == null || !itemList!!.isInstance(page)) continue
                    (items?.get(page) as? List<*>)?.forEach { c -> if (c != null) runCatching { apply(c) } }
                }
            }
        }
        // The replies row keeps its own total (with the comment beside it) and says "View total - shown".
        env.findClass(MORE)?.declaredMethods?.firstOrNull { it.name == "onBindItemView" && it.parameterTypes.size == 1 }?.let { bind ->
            Hooks.before(bind) { call ->
                if (!Prefs.hasCommentCounts && realTotals.isEmpty()) return@before
                val item = call.args[0] ?: return@before
                runCatching { applyTotal(item) }.onFailure { Diary.e(id, "could not set the replies row", it) }
            }
        }
        val comments = panel.declaredFields.firstOrNull { it.type == comment }?.apply { isAccessible = true }
        val setList = panel.declaredMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) && m.returnType == Void.TYPE && m.parameterTypes.contentEquals(arrayOf(List::class.java))
        }
        if (comments == null || setList == null) {
            Diary.w(id, "the panel's comment or action list not found")
            return hooked > 0
        }
        Hooks.before(setList) { call ->
            @Suppress("UNCHECKED_CAST")
            val list = call.args[0] as? MutableList<Any?> ?: return@before
            val target = comments.get(call.thisObject) ?: return@before
            runCatching { addActions(env, call.thisObject!!, target, list) }.onFailure { Diary.e(id, "could not add the actions", it) }
        }
        Diary.i(id, "${counts.size} count fields, $hooked row binds, panel ${setList.name}")
        return true
    }

    /** Puts the set numbers in [comment]'s fields, or the real ones back where none is set any more. */
    private fun apply(comment: Any) {
        val key = cid.invoke(comment) as? String ?: return
        synchronized(real) {
            for (count in counts) {
                val set = Prefs.commentCount(count.kind, key)
                val kept = real[comment]
                if (set == null) {
                    kept?.remove(count.field)?.let { count.field.set(comment, it) }
                    if (kept?.isEmpty() == true) real.remove(comment)
                    continue
                }
                if (kept?.containsKey(count.field) != true) real.getOrPut(comment) { HashMap() }[count.field] = count.field.get(comment)!!
                val value: Any = if (count.field.type == java.lang.Long.TYPE) set else set.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                count.field.set(comment, value)
            }
        }
    }

    /**
     * In the replies row's item, the object that holds the comment (TikTok's reply
     * button data) also holds the total count: the long field equal to the
     * comment's real number of replies takes the number set.
     */
    private fun applyTotal(item: Any) {
        val extra = item.javaClass.declaredFields.asSequence()
            .mapNotNull { f -> runCatching { f.isAccessible = true; f.get(item) }.getOrNull() }
            .firstOrNull { o -> o.javaClass.declaredFields.any { it.type == commentType } } ?: return
        val c = app.riba.core.Reflect.fieldOfType(extra, commentType)?.get(extra) ?: return
        val key = cid.invoke(c) as? String ?: return
        val set = Prefs.commentCount('r', key)
        synchronized(realTotals) {
            val kept = realTotals[extra]
            if (set == null) {
                kept?.let { (field, value) -> field.setLong(extra, value) }
                realTotals.remove(extra)
                return
            }
            val field = kept?.first ?: run {
                val total = counts.firstOrNull { it.field.name == "replyCommentTotal" }?.field ?: return
                val original = (real[c]?.get(total) ?: total.get(c)) as? Long ?: return
                extra.javaClass.declaredFields.firstOrNull { f ->
                    f.type == java.lang.Long.TYPE && runCatching { f.isAccessible = true; f.getLong(extra) == original }.getOrDefault(false)
                }?.also { realTotals[extra] = it to original } ?: return
            }
            field.setLong(extra, set)
        }
    }

    /** Two actions of TikTok's own kind, made like the ones already in the list. */
    private fun addActions(env: Env, panel: Any, comment: Any, list: MutableList<Any?>) {
        val template = list.firstOrNull { it != null && actionConstructor(it.javaClass) != null } ?: return
        val make = actionConstructor(template.javaClass)!!
        val types = make.parameterTypes
        // The config is taken from an action already there; the key, label, icon and tap are ours.
        val res = env.app.resources
        fun icon(name: String) = res.getIdentifier(name, "raw", env.app.packageName).takeIf { it != 0 }
        val strings = Strings.of(res)
        val key = runCatching { cid.invoke(comment) as? String }.getOrNull() ?: return
        // In the group of "Copy" (the action whose key is "copy"), right after it; else at the end.
        val copy = list.indexOfFirst { a -> a != null && strings(a).contains("copy") }
        var at = if (copy >= 0) copy + 1 else list.size
        // The look (corners, group) of the action that was there: one in the middle of the group.
        val neighbour = list.getOrNull(copy).takeIf { copy >= 0 } ?: template
        val config = neighbour.javaClass.declaredFields.firstOrNull { it.type == types[4] }?.apply { isAccessible = true }?.get(neighbour)
        // TikTok's Copy puts "@author: " in front; the mod's copies the words alone.
        val text = (app.riba.core.Reflect.call(comment, "getText") as? String)?.trim().orEmpty()
        if (text.isNotEmpty()) {
            val copyText = function0(types[3]) {
                val activity = fragmentActivity(panel) ?: env.currentActivity ?: return@function0
                close(panel)
                CopyDescription.copy(activity, text, Strings.of(activity.resources).commentCopied)
            }
            // TikTok's own Copy, same icon and label, now copies the words alone; when it is
            // missing, ours is added instead.
            val own = list.getOrNull(copy).takeIf { copy >= 0 }
            val ownIcon = own?.let { a -> a.javaClass.declaredFields.firstOrNull { it.type == Integer::class.java }
                ?.let { f -> runCatching { f.isAccessible = true; f.get(a) as? Int }.getOrNull() } }
            val ownLabel = own?.let { a -> strings(a).firstOrNull { it != "copy" && it.isNotBlank() } }
            if (own != null && ownLabel != null) {
                list[copy] = make.newInstance("copy", ownIcon ?: icon("icon_doc_on_doc"), ownLabel, copyText, config, null)
            } else {
                list.add(at++, make.newInstance("riba_copy_text", icon("icon_doc_on_doc"), strings.copyCommentText, copyText, config, null))
            }
        }
        val photos = (app.riba.core.Reflect.call(comment, "getImageList") as? List<*>).orEmpty().filterNotNull().map { image ->
            listOf("originUrl", "cropUrl").flatMap { Saver.urls(app.riba.core.Reflect.field(image, it)?.get(image)) }
                .filterNot { it.contains("vvic") }.sortedBy { it.contains("heic") }
        }.filter { it.isNotEmpty() }
        if (photos.isNotEmpty()) {
            val save = function0(types[3]) {
                close(panel)
                Saver.savePictures(env.app, photos, "comment_$key")
            }
            list.add(at++, make.newInstance("riba_save_photo", icon("icon_arrow_down_to_line"), strings.saveCommentPhoto, save, config, null))
        }
        val sticker = stickerUrls(comment)
        if (sticker.isNotEmpty()) {
            val save = function0(types[3]) {
                close(panel)
                Saver.saveUrls(env.app, sticker, "sticker_$key", Saver.Kind.IMAGE)
            }
            list.add(at++, make.newInstance("riba_save_sticker", icon("icon_arrow_down_to_line"), strings.stickerDownload, save, config, null))
        }
        val voice = voiceUrls(comment)
        if (voice.isNotEmpty()) {
            val save = function0(types[3]) {
                close(panel)
                Saver.saveUrls(env.app, voice, "comment_$key", Saver.Kind.AUDIO, strings.savedVoice)
            }
            list.add(at++, make.newInstance("riba_save_voice", icon("icon_arrow_down_to_line"), strings.saveCommentVoice, save, config, null))
        }
        for ((label, kind) in listOf(strings.boostLikes to 'd', strings.boostReplies to 'r')) {
            val onClick = function0(types[3]) { ask(env, panel, key, kind) }
            val glyph = icon(if (kind == 'd') "icon_heart" else "icon_bubble_ellipsis_right")
            list.add(at++, make.newInstance("riba_boost_$kind", glyph, label, onClick, config, null))
        }
    }

    /** A sticker comment's addresses, the moving and the larger one first: getStickerStruct().animatedUrl / staticUrl. */
    private fun stickerUrls(comment: Any): List<String> {
        fun value(of: Any?, name: String) = of?.let { o -> runCatching { app.riba.core.Reflect.field(o, name)?.get(o) }.getOrNull() }
        val sticker = app.riba.core.Reflect.call(comment, "getStickerStruct") ?: return emptyList()
        return listOf("animatedUrl", "staticUrl").flatMap { kind ->
            val sizes = value(sticker, kind) ?: return@flatMap emptyList()
            sizes.javaClass.declaredFields.map { it.name }.sortedByDescending { it == "highResolutionUrl" }.flatMap { name ->
                value(sizes, name).takeIf { it?.javaClass?.simpleName == "UrlModel" }?.let(Saver::urls).orEmpty()
            }
        }.distinct()
    }

    /** A voice comment's addresses: getAudioStruct().audioModel.videoList, plain or in Base64 like the player's. */
    private fun voiceUrls(comment: Any): List<String> {
        fun value(of: Any?, name: String) = of?.let { o -> runCatching { app.riba.core.Reflect.field(o, name)?.get(o) }.getOrNull() }
        val files = value(value(app.riba.core.Reflect.call(comment, "getAudioStruct"), "audioModel"), "videoList") as? List<*>
        return files.orEmpty().flatMap { listOf(value(it, "mainUrl"), value(it, "backupUrl")) }.filterIsInstance<String>().mapNotNull { url ->
            if (url.startsWith("http")) url
            else runCatching { String(android.util.Base64.decode(url, android.util.Base64.DEFAULT)) }.getOrNull()?.takeIf { it.startsWith("http") }
        }.distinct()
    }

    private fun strings(item: Any): List<String> = item.javaClass.declaredFields.filter { it.type == String::class.java }
        .mapNotNull { f -> runCatching { f.isAccessible = true; f.get(item) as? String }.getOrNull() }

    /** TikTok's action class: a constructor (String key, Integer icon, String label, Function0 onClick, config, Function1). */
    private fun actionConstructor(cls: Class<*>): Constructor<*>? = cls.declaredConstructors.firstOrNull { c ->
        val p = c.parameterTypes
        p.size == 6 && p[0] == String::class.java && p[1] == Integer::class.java && p[2] == String::class.java &&
            p[3].name == "kotlin.jvm.functions.Function0" && p[5].name == "kotlin.jvm.functions.Function1"
    }?.apply { isAccessible = true }

    private fun ask(env: Env, panel: Any, key: String, kind: Char) {
        val activity = activityOf((panel as? android.app.Fragment)?.activity) ?: fragmentActivity(panel) ?: env.currentActivity ?: return
        close(panel)
        val s = Strings.of(activity.resources)
        InputSheet.show(activity, if (kind == 'd') s.boostLikes else s.boostReplies, s.boostHint, s.saveTitle) { text ->
            val value = parse(text)
            if (value == null) {
                android.widget.Toast.makeText(activity, s.boostWrong, android.widget.Toast.LENGTH_SHORT).show()
                return@show
            }
            Prefs.setCommentCount(kind, key, value.takeIf { it > 0 })
            redraw(activity)
        }
    }

    /** "1500", "1.5k", "2m": a number; 0 gives the real one back. */
    fun parse(text: String): Long? {
        val t = text.trim().lowercase().replace(',', '.').replace(" ", "")
        val (digits, times) = when {
            t.endsWith("k") || t.endsWith("к") -> t.dropLast(1) to 1_000.0
            t.endsWith("m") || t.endsWith("м") -> t.dropLast(1) to 1_000_000.0
            t.endsWith("b") || t.endsWith("б") -> t.dropLast(1) to 1_000_000_000.0
            else -> t to 1.0
        }
        val number = digits.toDoubleOrNull() ?: return null
        if (number < 0 || number * times > 9e15) return null
        return (number * times).toLong()
    }

    /** Makes every comment list on screen bind its rows again, so they read the new numbers. */
    private fun redraw(activity: Activity) {
        val cell = activity.classLoader.let { runCatching { Class.forName(CELL, false, it) }.getOrNull() } ?: return
        fun walk(v: View) {
            if (v.javaClass.name.endsWith("RecyclerView") || isRecycler(v.javaClass)) {
                val holder = runCatching {
                    val g = v as ViewGroup
                    (0 until g.childCount).firstNotNullOfOrNull { i ->
                        v.javaClass.getMethod("getChildViewHolder", View::class.java).invoke(v, g.getChildAt(i))
                    }
                }.getOrNull()
                if (holder != null && cell.isInstance(holder)) {
                    runCatching {
                        val adapter = v.javaClass.getMethod("getAdapter").invoke(v)
                        adapter?.javaClass?.getMethod("notifyDataSetChanged")?.invoke(adapter)
                    }
                    return
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.window.decorView)
    }

    private fun isRecycler(cls: Class<*>): Boolean {
        var c: Class<*>? = cls
        while (c != null) {
            if (c.name == "androidx.recyclerview.widget.RecyclerView") return true
            c = c.superclass
        }
        return false
    }

    /** Closes the panel: it is a fragment inside TikTok's sheet; the sheet has dismiss(). */
    private fun close(panel: Any) {
        runCatching {
            val sheet = panel.javaClass.declaredFields.firstOrNull { it.type.name == "com.bytedance.tux.sheet.sheet.TuxSheet" }
                ?.apply { isAccessible = true }?.get(panel)
            sheet?.javaClass?.getMethod("dismiss")?.invoke(sheet)
        }.onFailure { Diary.w(id, "could not close the panel", it) }
    }

    private fun fragmentActivity(fragment: Any): Activity? =
        runCatching { fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity }.getOrNull()

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    /** TikTok's own Function0, as a proxy that runs [block]. */
    private fun function0(type: Class<*>, block: () -> Unit): Any = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
        when (method.name) {
            "invoke" -> {
                runCatching(block).onFailure { Diary.e(id, "action failed", it) }
                unit(type.classLoader)
            }
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "TikTok Riba comment action"
            else -> null
        }
    }

    private fun unit(loader: ClassLoader?): Any? = runCatching {
        val unit = Class.forName("kotlin.Unit", true, loader)
        unit.declaredFields.first { Modifier.isStatic(it.modifiers) && it.type == unit }.apply { isAccessible = true }.get(null)
    }.getOrNull()
}
