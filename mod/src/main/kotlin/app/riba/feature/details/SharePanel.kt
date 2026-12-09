package app.riba.feature.details

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import app.riba.hook.MethodHook
import app.riba.ui.Glyph
import app.riba.ui.Strings
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * The mod's actions in the share panel of every video (and in the long-press
 * grid, which is the same adapter): Details, Copy description, Boost numbers.
 * Features add theirs with [add].
 *
 * Both panels are one adapter (anchor "share.adapter") that is handed its list of
 * actions through setData(List) (real name). An action is TikTok's action
 * interface, the one the save action (anchor "save.class") implements, with
 * key() and enable() (real names). Each of ours is a stand-in for that interface
 * built on one of the panel's own actions that knows the post (the save action
 * when there is one): every question TikTok asks it gets that action's answer,
 * except its key, that it is shown, and its tap (whichever of its (View or
 * Context, share package) calls the panel makes), which runs ours. In the share
 * panel TikTok draws its icon itself, like its own ones (tinted, on the round
 * backdrop): it does so only for keys it knows, so while a row is bound ours
 * answers with [KNOWN_KEY].
 */
object SharePanel : Feature {
    override val id = "details"

    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val SKELETON = "com.ss.android.ugc.aweme.share.core.ui.SkeletonSharePanelFragment"

    /** A key TikTok draws an icon for, and takes that icon from the action (some keys have a fixed one). */
    private const val KNOWN_KEY = "save"

    /** One action of the mod: [tap] gets the activity and the post (Aweme). */
    class Action(
        val key: String,
        val label: (Strings) -> String,
        val icon: (Int) -> android.graphics.drawable.Drawable,
        /** TikTok's own icon (a raw resource name) for panels that take icons as resources. */
        val rawIcon: String,
        val shown: () -> Boolean = { true },
        /** Whether this post (Aweme) gets it. */
        val fits: (Any) -> Boolean = { true },
        val tap: (Activity, Any) -> Unit,
    )

    private val actions = java.util.concurrent.CopyOnWriteArrayList<Action>()

    /** Adds [action] to every share panel from now on, after the ones added before it. */
    fun add(action: Action) {
        actions += action
    }

    init {
        add(Action("riba_details", { it.details }, { Glyph.info(it) }, "icon_info_circle") { activity, aweme -> DetailsSheet.show(activity, aweme) })
    }

    private class Handler(val action: Action, val template: Any, val aweme: Any) : InvocationHandler {
        /** TikTok is binding this action's row right now. */
        var binding = false

        /** TikTok drew the icon itself when it bound the row: leave it as it is. */
        var drawn = false

        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            val params = method.parameterTypes
            return when {
                method.name == "key" -> if (binding) KNOWN_KEY else action.key
                method.name == "enable" -> true
                method.name == "equals" -> proxy === args?.getOrNull(0)
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> "TikTok Riba ${action.key}"
                // A tap reaches the action as one of its (View or Context, share package)
                // calls, depending on the panel; showing the panel never makes such a call.
                isTap(method) -> {
                    val context = args?.firstNotNullOfOrNull { (it as? Context) ?: (it as? View)?.context }
                    if (System.currentTimeMillis() - lastOpen > 800) {
                        lastOpen = System.currentTimeMillis()
                        activityOf(context)?.let { activity ->
                            runCatching { action.tap(activity, aweme) }.onFailure { Diary.e(id, "${action.key} failed", it) }
                        }
                    }
                    null
                }
                // The list panel asks the action itself: its label as text (or set on a
                // TextView) and its icon as a resource id, where the template gives a picture.
                method.returnType == String::class.java && params.isEmpty() -> action.label(Strings.of(resources))
                method.returnType == Void.TYPE && params.contentEquals(arrayOf(TextView::class.java)) -> {
                    (args?.get(0) as? TextView)?.text = action.label(Strings.of(resources))
                    null
                }
                (method.returnType == Integer.TYPE || method.returnType == Integer::class.java) && params.isEmpty() -> {
                    val theirs = passOn(method, args)
                    if (app.riba.BuildConfig.DEV) Diary.i(id, "${action.key}: ${method.name} -> $theirs")
                    if (theirs is Int && isPicture(theirs)) iconRes(action) ?: theirs else theirs
                }
                // A row came on screen. The list panel has no icon for us yet, and tints
                // whatever it shows, so the colour here doesn't matter.
                method.returnType == Void.TYPE && params.firstOrNull() == ImageView::class.java -> {
                    if (!drawn) (args?.get(0) as? ImageView)?.setImageDrawable(action.icon(0xFF161823.toInt()))
                    if (app.riba.BuildConfig.DEV) Diary.i(id, "${action.key}: ${method.name} (drawn by TikTok: $drawn)")
                    null
                }
                else -> {
                    if (app.riba.BuildConfig.DEV && method.returnType == Void.TYPE && params.any { it.simpleName == "BaseSharePackage" }) Diary.i(id, "${action.key}: ${method.name}")
                    passOn(method, args)
                }
            }
        }

        private var lastOpen = 0L

        /**
         * The tap: a (View, share package) call (the row tapped, in the newer list
         * panel) or the (Context, share package) method that does the work, the save
         * action's tap (anchor "save.click"). Other (Context, package) calls come
         * while the panel only shows its rows, so they are no tap.
         */
        private fun isTap(method: Method): Boolean {
            val p = method.parameterTypes
            if (method.returnType != Void.TYPE || p.size != 2 || p[1].simpleName != "BaseSharePackage") return false
            return p[0] == View::class.java || (p[0] == Context::class.java && method.name == tapName)
        }

        private fun passOn(method: Method, args: Array<out Any?>?): Any? =
            // Anything that does something is not the save action's to do here.
            if (method.returnType == Void.TYPE) {
                null
            } else {
                try {
                    method.invoke(template, *(args ?: emptyArray()))
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
    }

    /** The name of the action interface's tap (anchor "save.click"). */
    private var tapName: String? = null
    private lateinit var resources: android.content.res.Resources
    private lateinit var packageName: String

    private fun isPicture(res: Int): Boolean =
        res != 0 && runCatching { resources.getResourceTypeName(res) }.getOrNull() in setOf("raw", "drawable")

    private fun iconRes(action: Action): Int? =
        resources.getIdentifier(action.rawIcon, "raw", packageName).takeIf { it != 0 }

    /** Our actions, built on [template] (an action of the panel that knows the post), for [list]'s panel. */
    private fun ours(actionType: Class<*>, template: Any, aweme: Any): List<Any> =
        actions.filter { runCatching { it.shown() && it.fits(aweme) }.getOrDefault(false) }
            .map { Proxy.newProxyInstance(actionType.classLoader, arrayOf(actionType), Handler(it, template, aweme)) }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        tapName = env.target.anchor("save.click")
        resources = env.base.resources
        packageName = env.base.packageName
        val save = env.target.anchor("save.class")?.let(env::findClass)
        val adapter = env.target.anchor("share.adapter")?.split(',')?.firstNotNullOfOrNull(env::findClass)
        val awemeClass = env.findClass(AWEME)
        if (save == null || adapter == null || awemeClass == null) {
            Diary.w(id, "no share panel anchors")
            return false
        }
        val action = save.interfaces.firstOrNull { i -> i.methods.any { it.name == "key" } && i.methods.any { it.name == "enable" } }
            ?: return false.also { Diary.w(id, "save action has no action interface") }
        val setData = adapter.getDeclaredMethod("setData", List::class.java)
        val bind = adapter.declaredMethods.firstOrNull { it.name == "onBindViewHolder" && it.parameterTypes.size == 2 }
        val listField = adapter.declaredFields.firstOrNull { it.type == List::class.java }?.apply { isAccessible = true }

        val added = Hooks.before(setData) { call ->
            val list = call.args[0] as? List<*> ?: return@before
            if (list.any { isOurs(it) }) return@before
            // An action of this panel that knows the post (the save action when the post has
            // one; any other otherwise, as some posts can't be saved): the stand-in answers
            // with it.
            val template = list.firstOrNull { save.isInstance(it) }
                ?: list.firstOrNull { it != null && action.isInstance(it) && Reflect.fieldOfType(it, awemeClass) != null }
                ?: return@before
            val aweme = Reflect.fieldOfType(template, awemeClass)?.get(template) ?: return@before
            val ours = ours(action, template, aweme)
            call.args[0] = ArrayList<Any?>(list.size + ours.size).apply {
                addAll(ours)
                addAll(list)
            }
        } != null

        val icons = if (bind != null && listField != null) {
            fun handler(call: HookCall): Handler? {
                val item = (listField.get(call.thisObject) as? List<*>)?.getOrNull(call.args[1] as? Int ?: return null)
                return if (isOurs(item)) Proxy.getInvocationHandler(item) as Handler else null
            }
            Hooks.hook(bind, object : MethodHook() {
                override fun before(call: HookCall) {
                    handler(call)?.binding = true
                }

                override fun after(call: HookCall) {
                    val ours = handler(call) ?: return
                    ours.binding = false
                    ours.drawn = call.throwable == null && iconRes(ours.action) != null
                }
            }) != null
        } else {
            false
        }
        // The panel's model: its list of actions passes through TikTok's reordering
        // (anchor share.order) for both the grid and the list panel.
        val model = env.target.anchor("share.order")?.split('#', limit = 2)?.takeIf { it.size == 2 }?.let { (cls, name) ->
            env.findClass(cls)?.declaredMethods?.firstOrNull { it.name == name && it.parameterTypes.contentEquals(arrayOf(List::class.java)) }
        }?.let { order ->
            Hooks.before(order) { call ->
                @Suppress("UNCHECKED_CAST")
                val list = call.args[0] as? MutableList<Any?> ?: return@before
                if (list.any { isOurs(it) }) return@before
                val template = list.firstOrNull { save.isInstance(it) }
                    ?: list.firstOrNull { it != null && action.isInstance(it) && Reflect.fieldOfType(it, awemeClass) != null }
                    ?: return@before
                val aweme = Reflect.fieldOfType(template, awemeClass)?.get(template) ?: return@before
                // Right after Save (in its group), or at the end.
                val at = list.indexOf(template).takeIf { it >= 0 }?.plus(1) ?: list.size
                list.addAll(at, ours(action, template, aweme))
            } != null
        } ?: false
        // The newer panel (SkeletonSharePanelFragment, real name) keeps a model of the
        // panel (the type of its field that holds the share package and lists) whose
        // constructor may take the actions as they are, without the reordering above:
        // after it is made, its list of actions gets ours too.
        val built = env.findClass(SKELETON)?.declaredFields?.map { it.type }?.firstOrNull { type ->
            type.declaredFields.any { it.type.simpleName == "BaseSharePackage" } && type.declaredFields.any { it.type == List::class.java }
        }?.let { modelType ->
            val lists = modelType.declaredFields.filter { it.type == List::class.java }.onEach { it.isAccessible = true }
            modelType.declaredConstructors.count { c ->
                Hooks.after(c) { call ->
                    val panelModel = call.thisObject ?: return@after
                    for (field in lists) {
                        val list = field.get(panelModel) as? List<*> ?: continue
                        if (list.none { it != null && action.isInstance(it) } || list.any { isOurs(it) }) continue
                        val template = list.firstOrNull { save.isInstance(it) }
                            ?: list.firstOrNull { it != null && action.isInstance(it) && Reflect.fieldOfType(it, awemeClass) != null }
                            ?: continue
                        val aweme = Reflect.fieldOfType(template, awemeClass)?.get(template) ?: continue
                        val at = list.indexOf(template) + 1
                        field.set(panelModel, ArrayList<Any?>(list).apply { addAll(at, ours(action, template, aweme)) })
                    }
                } != null
            }
        } ?: 0
        Diary.i(id, "panel: $added, icons: $icons, model: $model, skeleton: $built")
        return added
    }

    private fun isOurs(item: Any?): Boolean =
        item != null && Proxy.isProxyClass(item.javaClass) && Proxy.getInvocationHandler(item) is Handler

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
