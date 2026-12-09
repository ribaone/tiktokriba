package app.riba.feature.server

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextSwitcher
import android.widget.TextView
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Badges and SCAM marks (Marks) next to people's names outside their profile,
 * the names drawn in their owners' styles, and avatar frames (AvatarFrames) on
 * the avatars next to those names:
 *  - comments: a row (BaseCommentCell / CommentItemCell, real names) binds a
 *    Comment, whose getUser() is the author; the mark goes on the view showing
 *    their name;
 *  - a video's author: VideoAuthorInfoRelationAssem (real name) gets the post
 *    (VideoItemParams) and holds the TuxTextViews with the author's name;
 *  - the chat title: BaseSingleChatTitleBarCenterAssem (real name) shows the
 *    other person's name; who that is comes from the chat's id (0:1:uid:uid) in
 *    the chat screen's extras;
 *  - lists of people (followers and following, friends to add, searching the
 *    inbox, notifications...): most of TikTok's lists are PowerList, whose rows
 *    (PowerCell, real name) all bind through one method. A row whose item holds
 *    a User (in it, or one or two steps in) and shows that user's name alone in
 *    a view gets the style there and the frame on its avatar. A name inside a
 *    sentence ("X liked your video") is left alone: the style would run over
 *    the whole sentence.
 */
object NameMarks : Feature {
    override val id = "namemarks"

    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private const val AUTHOR_INFO = "com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoAuthorInfoRelationAssem"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val CHAT_TITLE = "com.ss.android.ugc.aweme.im.chatroom.common.titlebar.BaseSingleChatTitleBarCenterAssem"
    private val CHAT_ID = Regex("""0:1:(\d+):(\d+)""")
    /** A one-to-one chat in the inbox list (real name): binds a VO whose extra holds the IMUser. */
    private const val INBOX_CELL = "com.ss.android.ugc.aweme.im.chatlist.impl.ui.viewholder.chatlistvo.ChatListSingleChatVH"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.contacts.api.model.IMUser"
    private const val PROFILE_USERNAME = "com.ss.android.ugc.profile.business.ur.platform.AccountUserNameProtocol"
    private const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
    private const val LIVE_USER = "com.bytedance.android.live.base.model.user.User"
    private const val POWER_CELL = "com.bytedance.ies.powerlist.PowerCell"
    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        var hooked = 0
        val comment = env.findClass(COMMENT)
        if (comment != null) {
            val cells = app.riba.feature.text.CommentCounts.CELLS
            cells.mapNotNull(env::findClass).flatMap(app.riba.feature.text.CommentCounts::binds)
                .forEach { bind ->
                    if (Hooks.after(bind) { call ->
                            val item = call.args[0] ?: return@after
                            val c = if (comment.isInstance(item)) item else Reflect.fieldOfType(item, comment)?.get(item) ?: return@after
                            val row = Reflect.field(call.thisObject!!, "itemView")?.get(call.thisObject) as? View ?: return@after
                            markUser(row, Reflect.call(c, "getUser"))
                        } != null) hooked++
                }
        }
        val aweme = env.findClass(AWEME)
        env.findClass(AUTHOR_INFO)?.let { assem ->
            val names = assem.declaredFields.filter { View::class.java.isAssignableFrom(it.type) }.onEach { it.isAccessible = true }
            titleId = env.base.resources.getIdentifier("title", "id", env.target.originalPackage ?: env.base.packageName)
            // The post comes in through a method taking VideoItemParams, or in 48 through the
            // component's generic bind, which takes Object (the typed one runs before the views exist).
            assem.declaredMethods.filter { m ->
                m.parameterTypes.size == 1 && m.name != "equals" &&
                    (m.parameterTypes[0].simpleName == "VideoItemParams" || m.parameterTypes[0] == Any::class.java)
            }.forEach { bind ->
                if (Hooks.after(bind) { call ->
                        val params = call.args[0]?.takeIf { it.javaClass.simpleName == "VideoItemParams" } ?: return@after
                        val post = aweme?.let { Reflect.fieldOfType(params, it)?.get(params) } ?: Reflect.call(params, "getAweme") ?: return@after
                        val author = Reflect.call(post, "getAuthor") ?: return@after
                        val anchor = names.firstNotNullOfOrNull { it.get(call.thisObject) as? View }
                        if (app.riba.BuildConfig.DEV) Diary.i(id, "author bind ${Reflect.call(author, "getUid")} in ${bind.name}, anchor ${anchor?.javaClass?.simpleName}")
                        anchor ?: return@after
                        retry(anchor, 10) { mark(anchor, author, it == 0) }
                    } != null) hooked++
            }
        }
        // The chat's title: the other person's name in the bar on top. The title is told
        // the person (getUser(); a method taking their IMUser) and the name (a method
        // taking a String); after either, the name views showing them get the marks.
        env.findClass(CHAT_TITLE)?.let { title ->
            val texts = title.declaredFields.filter { TextView::class.java.isAssignableFrom(it.type) || it.type == TextSwitcher::class.java }.onEach { it.isAccessible = true }
            val imUser = env.findClass(IM_USER)
            title.declaredMethods.filter { m ->
                m.returnType == Void.TYPE && (m.parameterTypes.contentEquals(arrayOf(String::class.java)) ||
                    (imUser != null && m.parameterTypes.contentEquals(arrayOf(imUser))) || (m.name == "onResume" && m.parameterTypes.isEmpty()))
            }.forEach { told ->
                if (Hooks.after(told) { call -> markTitle(env, call.thisObject ?: return@after, texts, call.args.getOrNull(0)) } != null) hooked++
            }
        }
        // The inbox: each one-to-one chat's row. Its bind methods take the row's VO; the
        // other person is the IMUser in the VO's extra, and their name is in the row.
        env.findClass(INBOX_CELL)?.let { cell ->
            cell.declaredMethods.filter { m ->
                m.parameterTypes.size == 1 && !m.parameterTypes[0].isPrimitive && !m.parameterTypes[0].name.startsWith("android") &&
                    !m.parameterTypes[0].name.startsWith("java")
            }.forEach { bind ->
                if (Hooks.after(bind) { call ->
                        val vo = call.args[0] ?: return@after
                        val extra = Reflect.call(vo, "getExtra")
                        val user = extra?.let { Reflect.call(it, "getImUser") }
                        if (user == null) {
                            if (app.riba.BuildConfig.DEV) Diary.i(id, "inbox ${bind.name}(${vo.javaClass.simpleName}): no user in ${extra?.javaClass?.simpleName}")
                            return@after
                        }
                        val row = Reflect.field(call.thisObject!!, "itemView")?.get(call.thisObject) as? View ?: return@after
                        markUser(row, user, listOfNotNull(Reflect.call(vo, "getName") as? String))
                    } != null) hooked++
            }
        }
        // Lists of people: every PowerList row, after it binds its item.
        val user = listOfNotNull(env.findClass(USER), env.findClass(LIVE_USER)).takeIf { it.isNotEmpty() }?.let(Users::Kinds)
        val powerCell = env.findClass(POWER_CELL)
        // Other lists (searching people, among others): any RecyclerView row once its
        // adapter bound it, when the row keeps the User it shows.
        // RecyclerView.Adapter is renamed in TikTok's build; RecyclerView itself is not, and says what its adapter is.
        val adapterType = env.findClass(RECYCLER)?.let { rv -> runCatching { rv.getMethod("getAdapter").returnType }.getOrNull() }
        if (user != null) adapterType?.let { adapter ->
            adapter.declaredMethods.firstOrNull { it.name == "bindViewHolder" && it.parameterTypes.size == 2 }?.let { bind ->
                if (Hooks.after(bind) { call ->
                        val holder = call.args[0] ?: return@after
                        if (powerCell?.isInstance(holder) == true) return@after
                        val type = holder.javaClass.name
                        if (type.startsWith("com.ss.android.ugc.aweme.comment") || type.startsWith("com.ss.android.ugc.aweme.im.")) return@after
                        val who = Users.of(holder, user) ?: return@after
                        val row = Reflect.field(holder, "itemView")?.get(holder) as? View ?: return@after
                        markUser(row, who, exact = true, place = "list ${holder.javaClass.simpleName}")
                    } != null) hooked++
            }
        }
        if (user != null) powerCell?.let { cell ->
            cell.declaredMethods.firstOrNull { it.name.startsWith("bindItem") && it.parameterTypes.size == 1 }?.let { bind ->
                if (Hooks.after(bind) { call ->
                        val holder = call.thisObject ?: return@after
                        // Comments and the inbox have their own, which know whose name is whose.
                        val type = holder.javaClass.name
                        if (type.startsWith("com.ss.android.ugc.aweme.comment") || type.startsWith("com.ss.android.ugc.aweme.im.")) return@after
                        val item = call.args[0] ?: return@after
                        val who = Users.of(item, user) ?: return@after
                        val row = Reflect.field(holder, "itemView")?.get(holder) as? View ?: return@after
                        markUser(row, who, exact = true, place = "list ${holder.javaClass.simpleName}")
                    } != null) hooked++
            }
        }
        // Your own profile: its @username component (real name) hands out the view with
        // the username (a no-argument method returning TuxTextView) and is told the name.
        // Someone else's profile is ProfileBadge's.
        env.findClass(PROFILE_USERNAME)?.let { component ->
            val view = component.declaredMethods.firstOrNull { it.parameterTypes.isEmpty() && TextView::class.java.isAssignableFrom(it.returnType) }
                ?.apply { isAccessible = true }
            fun markOwn(thisObject: Any?) {
                val label = runCatching { view?.invoke(thisObject) as? TextView }.getOrNull() ?: return
                val me = Account.uid(env) ?: return
                val user = app.riba.feature.text.ProfileCopy.userOf(thisObject ?: return)
                val uid = user?.let { Reflect.call(it, "getUid") as? String }
                if (uid != null && uid != me) return
                // The component's view is a copy kept for an animation; the one on screen is
                // another view with the same @username, shown a moment later. Every shown view
                // in the window with it gets the marks.
                // The same component shows other people's @username too, and who it is for is not
                // always known: only the view with your own @username is marked.
                val mine = (Reflect.call(Account.user(env), "getUniqueId") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return
                retry(label, 20) {
                    val handle = label.text?.toString()?.trim()?.takeIf { it.startsWith("@") } ?: return@retry false
                    if (Marks.nameOf(handle).removePrefix("@") != mine) return@retry true
                    val shown = mutableListOf<TextView>()
                    val name = Marks.nameOf(handle)
                    collect(label.rootView, shown) { v -> v is TextView && v.isShown && v.text?.let { Marks.nameOf(it.toString()) } == name }
                    shown.forEach { Marks.apply(it, me, style = false) }
                    // The big name above and the avatar beside it: in your style and frame.
                    shown.firstOrNull()?.let { at ->
                        val nickname = (Reflect.call(Account.user(env), "getNickname") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ProfileBadge.decorate(at, me, nickname)
                    }
                    shown.isNotEmpty()
                }
            }
            component.declaredMethods.filter { (it.parameterTypes.contentEquals(arrayOf(String::class.java)) && it.returnType == Void.TYPE) || it.name == "onStateChanged" }
                .forEach { m -> if (Hooks.after(m) { call -> markOwn(call.thisObject) } != null) hooked++ }
        }
        Diary.i(id, "$hooked places")
        return hooked > 0
    }

    /** The chat title [owner]'s name views get the other person's marks; [arg] is what it was just told. */
    private fun markTitle(env: Env, owner: Any, texts: List<java.lang.reflect.Field>, arg: Any?) {
        val views = texts.flatMap { f ->
            when (val v = f.get(owner)) {
                is TextSwitcher -> (0 until v.childCount).mapNotNull { v.getChildAt(it) as? TextView }
                is TextView -> listOf(v)
                else -> emptyList()
            }
        }
        val anchor = views.firstOrNull() ?: return
        val person = Reflect.call(owner, "getUser") ?: arg?.takeIf { it !is String }
        val names = listOfNotNull(
            (arg as? String), person?.let { Reflect.call(it, "getNickname") as? String },
            person?.let { Reflect.call(it, "getDisplayName") as? String }, person?.let { Reflect.call(it, "getUniqueId") as? String },
        ).map(::plain).filter { it.isNotEmpty() }.distinct()
        retry(anchor, 10) { left ->
            val uid = person?.let { Reflect.call(it, "getUid")?.toString() }?.takeIf { it.isNotBlank() && it != "0" }
                ?: peerOf(env, anchor.context) ?: peerIn(env, owner)
            val shown = views.filter { v -> v.text?.toString()?.let(::plain)?.let { t -> names.any { t.startsWith(it) } } == true }
            if (app.riba.BuildConfig.DEV && (left == 0 || shown.isNotEmpty())) Diary.i(id, "chat title $names: uid $uid, ${shown.size} view(s)")
            if (uid == null || shown.isEmpty()) return@retry false
            shown.forEach { Marks.apply(it, uid) }
            frame("chat title", AvatarFrames.near(anchor, 5), uid)
            true
        }
    }

    /** [text] without the invisible marks TikTok puts around names (text direction, the verified check). */
    /**
     * Where [name] ends in [text] when the text starts with it and a space follows
     * (a sentence about them), counting the direction marks TikTok wraps names in
     * (\u200E, \u2068 ... \u2069); null when it does not start so.
     */
    internal fun leadingName(text: String, name: String): Int? {
        fun mark(c: Char) = c in '\u200E'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'
        var i = 0
        var j = 0
        while (j < name.length) {
            if (i >= text.length) return null
            when {
                text[i] == name[j] -> { i++; j++ }
                mark(text[i]) -> i++
                else -> return null
            }
        }
        while (i < text.length && mark(text[i])) i++
        return i.takeIf { it < text.length && text[it] == ' ' }
    }

    private fun plain(text: String) = text.replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFFFC]"), "").trim()

    /** In a comment [row], the view showing [user]'s name gets their marks. */
    /**
     * [user]'s name in [row] gets their marks and style, their avatar there their frame.
     * [exact]: only a view showing the name alone (lists, where names also sit in sentences).
     */
    private fun markUser(row: View, user: Any?, shown: List<String> = emptyList(), exact: Boolean = false, place: String = "row") {
        user ?: return
        // A stream's User (livesdk) has its id as getId and its @username as getDisplayId.
        val uid = (Reflect.call(user, "getUid") ?: Reflect.call(user, "getIdStr") ?: Reflect.call(user, "getId"))
            ?.toString()?.takeIf { it.isNotBlank() && it != "0" } ?: return
        val names = (shown + listOfNotNull(
            Reflect.call(user, "getNickname") as? String, Reflect.call(user, "getNickName") as? String,
            Reflect.call(user, "getDisplayName") as? String, Reflect.call(user, "getUniqueId") as? String,
            Reflect.call(user, "getDisplayId") as? String,
        )).map(::plain).filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return
        // The row's name is set a moment after the bind: look for it a few times.
        retry(row, 10) { left ->
            val label = find(row) { v ->
                v is TextView && v.text?.let { Marks.nameOf(it.toString()) }?.let(::plain)?.let { t -> names.any { if (exact) t == it else t.startsWith(it) } } == true
            } as? TextView
            if (label == null && exact) {
                // A notice: the name starts a sentence. Only the name is styled, no marks after the sentence.
                var leading = 0
                val sentence = find(row) { v ->
                    val text = (v as? TextView)?.text?.toString() ?: return@find false
                    leading = names.firstNotNullOfOrNull { leadingName(text, it) } ?: return@find false
                    true
                } as? TextView ?: return@retry left == 0
                Marks.apply(sentence, uid, leading = leading)
                frame(place, AvatarFrames.largest(row), uid)
                return@retry true
            }
            if (label == null && left == 0 && app.riba.BuildConfig.DEV) {
                val all = mutableListOf<TextView>()
                collect(row, all) { it is TextView && !it.text.isNullOrBlank() }
                Diary.i(id, "no comment name for $uid $names: " + all.take(10).joinToString { it.text.take(20) })
            }
            label ?: return@retry false
            Marks.apply(label, uid)
            frame(place, AvatarFrames.largest(row), uid)
            true
        }
    }

    /** Places where an avatar was looked for, to say once in the diary what was found there. */
    private val told = HashSet<String>()

    /** [avatar] (found at [place]) gets [uid]'s frame. */
    private fun frame(place: String, avatar: View?, uid: String) {
        if (told.add(place)) Diary.i(id, "avatar at $place: ${avatar?.let { "${it.javaClass.name} ${it.width}x${it.height}" } ?: "none"}")
        avatar?.let { AvatarFrames.put(it, uid) }
    }

    /** The author's name on a video: the view with id "title" in the post's cell. */
    private var titleId = 0

    /**
     * From [anchor] (a view of the post's author block) up, the first "title" view
     * showing the [author]'s name gets their marks; false while none shows it yet.
     */
    private fun mark(anchor: View, author: Any, last: Boolean = false): Boolean {
        val uid = (Reflect.call(author, "getUid") as? String)?.takeIf { it.isNotBlank() && it != "0" } ?: return true
        val names = listOfNotNull(Reflect.call(author, "getNickname") as? String, Reflect.call(author, "getUniqueId") as? String)
            .map(::plain).filter { it.isNotEmpty() }
        if (titleId == 0 || names.isEmpty()) return true
        var node = anchor.parent as? ViewGroup
        var depth = 0
        while (node != null && depth++ < 12) {
            val label = find(node) { v -> v.id == titleId && v is TextView && v.text?.toString()?.let(::plain)?.let { t -> names.any { t.startsWith(it) } } == true } as? TextView
            if (label != null) {
                Marks.apply(label, uid)
                frame("video", AvatarFrames.near(anchor, 14), uid)
                return true
            }
            node = node.parent as? ViewGroup
        }
        if (last && app.riba.BuildConfig.DEV) {
            // What there is around the author block, to see where the name went.
            val all = mutableListOf<TextView>()
            var top: View = anchor
            repeat(6) { (top.parent as? View)?.let { top = it } }
            collect(top, all) { it is TextView && !it.text.isNullOrBlank() }
            Diary.i(id, "no name for $uid ${names}: " + all.take(15).joinToString { v ->
                "${runCatching { v.resources.getResourceEntryName(v.id) }.getOrDefault("?")}=${v.text.take(20)}" })
        }
        return false
    }

    /** Runs [step] on [view]'s thread until it says done, [left] more times at most, 150 ms apart: TikTok sets names a moment after binding. */
    private fun retry(view: View, left: Int, step: (left: Int) -> Boolean) {
        view.postDelayed({
            val done = runCatching { step(left) }.onFailure { Diary.w(id, "marking failed", it) }.getOrDefault(true)
            if (!done && left > 0) retry(view, left - 1, step)
        }, 150)
    }

    /** The other person of the single chat on screen, from its id in the screen's extras. */
    private fun peerOf(env: Env, context: Context): String? {
        val extras = activityOf(context)?.intent?.extras ?: return null
        val me = Account.uid(env)
        val found = search(extras, 0) ?: return null
        return listOf(found.groupValues[1], found.groupValues[2]).firstOrNull { it != me }
    }

    /**
     * The other person of a chat, from a chat id ("0:1:uid:uid") somewhere in
     * [root]'s fields: TikTok 48 opens a chat as a fragment of the main screen,
     * whose extras do not have it, while the title's view models and the
     * fragment's arguments do. Looks a few steps deep, at a few hundred objects.
     */
    private fun peerIn(env: Env, root: Any): String? {
        val me = Account.uid(env)
        val seen = java.util.IdentityHashMap<Any, Boolean>()
        var level = listOf(root)
        repeat(5) {
            val next = mutableListOf<Any>()
            for (obj in level) {
                if (seen.size > 600 || seen.put(obj, true) != null) continue
                val found = when (obj) {
                    is String -> CHAT_ID.find(obj)
                    is Bundle -> search(obj, 0)
                    else -> null
                }
                if (found != null) return listOf(found.groupValues[1], found.groupValues[2]).firstOrNull { it != me }
                if (obj is String || obj is Bundle || obj is View || obj is Context || obj is Number || obj is Boolean) continue
                val cls = obj.javaClass
                if (cls.isArray || cls.name.startsWith("java.") || cls.name.startsWith("android.")) continue
                var c: Class<*>? = cls
                while (c != null && c != Any::class.java) {
                    for (f in c.declaredFields) {
                        if (java.lang.reflect.Modifier.isStatic(f.modifiers) || f.type.isPrimitive) continue
                        runCatching { f.isAccessible = true; f.get(obj) }.getOrNull()?.let(next::add)
                    }
                    c = c.superclass
                }
            }
            level = next
        }
        return null
    }

    private fun search(bundle: Bundle, depth: Int): MatchResult? {
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            val value = runCatching { bundle.get(key) }.getOrNull() ?: continue
            if (value is Bundle && depth < 3) search(value, depth + 1)?.let { return it }
            CHAT_ID.find(value.toString())?.let { return it }
        }
        return null
    }

    private fun collect(view: View, into: MutableList<TextView>, match: (View) -> Boolean) {
        if (match(view)) into += view as TextView
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), into, match)
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
