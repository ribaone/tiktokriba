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
 * Badges and SCAM marks (Marks) next to people's names outside their profile:
 *  - comments: a row (BaseCommentCell / CommentItemCell, real names) binds a
 *    Comment, whose getUser() is the author; the mark goes on the view showing
 *    their name;
 *  - a video's author: VideoAuthorInfoRelationAssem (real name) gets the post
 *    (VideoItemParams) and holds the TuxTextViews with the author's name;
 *  - the chat title: BaseSingleChatTitleBarCenterAssem (real name) shows the
 *    other person's name; who that is comes from the chat's id (0:1:uid:uid) in
 *    the chat screen's extras.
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
                    shown.forEach { Marks.apply(it, me) }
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
            true
        }
    }

    /** [text] without the invisible marks TikTok puts around names (text direction, the verified check). */
    private fun plain(text: String) = text.replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFFFC]"), "").trim()

    /** In a comment [row], the view showing [user]'s name gets their marks. */
    private fun markUser(row: View, user: Any?, shown: List<String> = emptyList()) {
        user ?: return
        val uid = Reflect.call(user, "getUid")?.toString()?.takeIf { it.isNotBlank() && it != "0" } ?: return
        val names = (shown + listOfNotNull(
            Reflect.call(user, "getNickname") as? String, Reflect.call(user, "getNickName") as? String,
            Reflect.call(user, "getDisplayName") as? String, Reflect.call(user, "getUniqueId") as? String,
        )).map(::plain).filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return
        // The row's name is set a moment after the bind: look for it a few times.
        retry(row, 10) { left ->
            val label = find(row) { v -> v is TextView && v.text?.toString()?.let(::plain)?.let { t -> names.any { t.startsWith(it) } } == true } as? TextView
            if (label == null && left == 0 && app.riba.BuildConfig.DEV) {
                val all = mutableListOf<TextView>()
                collect(row, all) { it is TextView && !it.text.isNullOrBlank() }
                Diary.i(id, "no comment name for $uid $names: " + all.take(10).joinToString { it.text.take(20) })
            }
            label ?: return@retry false
            Marks.apply(label, uid)
            true
        }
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
