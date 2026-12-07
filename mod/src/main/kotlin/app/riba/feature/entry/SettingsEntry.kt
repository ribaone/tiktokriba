package app.riba.feature.entry

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import app.riba.hook.MethodHook
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import java.util.Arrays

/**
 * "TikTok Riba" as a real row of TikTok's own Settings and privacy screen,
 * the first row of its first group.
 *
 * That screen is Compose, and every row on it is a cell TikTok already ships.
 * One of them, the debug cell of the Support group, is in every release but
 * only listed in internal builds. All groups end up in one list that is drawn
 * by the type of each item, not by the group it came from, so that cell can be
 * listed anywhere. The mod lists it at the top, and dresses it:
 *  - TopGroupVM.defaultState(): the top group's items get OPEN_DEBUG; the
 *    group's own cell lookup (used by settings search) is told to skip it,
 *    since it belongs to another group;
 *  - the screen sorts the merged list by item type, which would put it last,
 *    so after that sort (Arrays.sort) it is moved above the first header,
 *    where it stands as a card of its own;
 *  - OpenDebugCellVM.defaultState(): the cell's state gets our icon and our
 *    click handler;
 *  - its title is a string resource, so Resources.getString answers that one
 *    id with our name.
 * Drawing, spacing, dark theme, ripple and search come from TikTok itself.
 *
 * Everything is reached by names that survive TikTok's obfuscation (class
 * names, Kotlin's defaultState, enum constants, generic signatures) or by
 * types, never by the obfuscated member names that change every release.
 */
object SettingsEntry : Feature {
    override val id = "entry"

    private const val GROUPS = "com.ss.android.ugc.aweme.setting.ui.rvmpcompose.group"
    private const val HOST_GROUP = "$GROUPS.top.TopGroupVM"
    private const val SUPPORT_GROUP = "$GROUPS.support.SupportGroupVM"
    private const val CELL_VM = "$GROUPS.BaseCellSettingsVM"
    private const val DEBUG_CELL = "$GROUPS.support.cells.OpenDebugCellVM"
    private const val ROW = "OPEN_DEBUG"

    /** The string resource the debug cell is titled with; we answer it with our name. */
    @Volatile
    private var titleRes = 0

    private lateinit var env: Env

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        this.env = env
        val host = env.findClass(HOST_GROUP)
        val support = env.findClass(SUPPORT_GROUP)
        val cellVm = env.findClass(CELL_VM)
        val cell = env.findClass(DEBUG_CELL)
        if (host == null || support == null || cellVm == null || cell == null) {
            Diary.w(id, "settings screen classes are not in this TikTok; no entry")
            return false
        }
        // The item enums of both groups, from BaseGroupSettingsVM<Item, State>.
        val hostItems = itemType(host)
        val row = itemType(support)?.enumConstants?.firstOrNull { (it as Enum<*>).name == ROW }
        if (hostItems == null || row == null) {
            Diary.w(id, "no $ROW row or group item type in this TikTok")
            return false
        }

        val listed = Hooks.after(defaultState(host)) { call -> call.result = withRow(call.result, row) }
        // Settings search asks each group for the cell of each of its items; ours is not the
        // top group's to make (it would not even fit its enum), so the group answers "none".
        val fragment = env.findClass("androidx.fragment.app.Fragment")
        val lookup = host.declaredMethods.firstOrNull {
            it.parameterCount == 2 && !it.isBridge && cellVm.isAssignableFrom(it.returnType) &&
                (fragment == null || it.parameterTypes[0] == fragment)
        }?.let { m -> Hooks.before(m) { call -> if (!hostItems.isInstance(call.args[1])) call.result = null } }
        val dressed = Hooks.after(defaultState(cell)) { call -> dress(call.result) }
        // The screen sorts all groups' items together by item type (group rank * 100 + ordinal),
        // which would send our Support-group item to the bottom. It sorts with Arrays.sort;
        // right after that, our row is moved to just below the first section header.
        val sorted = Hooks.after(
            Arrays::class.java.getMethod("sort", Array<Any>::class.java, Comparator::class.java),
        ) { call -> lift(call.args[0] as? Array<Any?>, row) }

        // The row's title and icon are resources. TikTok's screens use their own Resources
        // subclass (for its translations) that overrides getString/getText, so every
        // Resources class an activity actually uses is covered, not just the framework's.
        cover(Resources::class.java)
        env.app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: android.os.Bundle?) {
                runCatching { cover(activity.resources.javaClass) }
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        // Context.getString/getDrawable are final and tiny; make sure ART calls the hooked Resources methods.
        Hooks.deoptimize(Context::class.java.getMethod("getString", Int::class.javaPrimitiveType))
        Hooks.deoptimize(Context::class.java.getMethod("getDrawable", Int::class.javaPrimitiveType))

        if (lookup == null) Diary.w(id, "the top group's cell lookup was not found; settings search may misbehave")
        Diary.i(id, "ready")
        return listed != null && dressed != null && lookup != null && sorted != null
    }

    /**
     * Moves [row] to just above the first section header of [items], in place.
     * TikTok joins neighbouring rows of the same group into one card; ours is of
     * another group, so up there it is a card of its own, before every section.
     */
    private fun lift(items: Array<Any?>?, row: Any) {
        items ?: return
        val at = items.indexOfFirst { it === row }
        if (at < 0) return
        val header = items.indexOfFirst { (it as? Enum<*>)?.name == "SECTION_HEADER" }
        val target = if (header in 0 until at) header else 0
        if (target >= at) return
        System.arraycopy(items, target, items, target + 1, at - target)
        items[target] = row
    }

    /** Our title for the debug cell's string id. */
    private val title = object : MethodHook() {
        override fun before(call: HookCall) {
            val res = titleRes
            if (res != 0 && call.args[0] == res) call.result = Strings.of(call.thisObject as? Resources).entryTitle
        }
    }

    /**
     * Our own 24dp fish for the row's icon. The icon id is the launcher foreground
     * (a vector the patcher already replaced), but that one is drawn for a launcher's
     * 108dp mask; Compose loads vectors with Resources.getXml, so that call gets the
     * small, centred glyph the patcher put in the apk as a plain file.
     */
    private val icon = object : MethodHook() {
        override fun before(call: HookCall) {
            val res = env.target.glyphRes
            val file = env.target.glyphFile ?: return
            if (res != 0 && call.args[0] == res) {
                val resources = call.thisObject as? Resources ?: return
                runCatching { call.result = resources.assets.openXmlResourceParser(file) }
                    .onFailure { Diary.w(id, "could not open $file", it) }
            }
        }
    }

    /** The same glyph for TUX's icon loader, which asks for a Drawable: context.getDrawable(id). */
    private val drawable = object : MethodHook() {
        override fun before(call: HookCall) {
            val res = env.target.glyphRes
            val file = env.target.glyphFile ?: return
            if (res != 0 && call.args[0] == res) {
                val resources = call.thisObject as? Resources ?: return
                val theme = call.args.getOrNull(1) as? Resources.Theme
                runCatching {
                    resources.assets.openXmlResourceParser(file).use { parser ->
                        call.result = android.graphics.drawable.Drawable.createFromXml(resources, parser, theme)
                    }
                }.onFailure { Diary.w(id, "could not draw $file", it) }
            }
        }
    }

    private val covered = HashSet<Class<*>>()

    /** Hooks getString/getText/getXml(int) on [cls] and every superclass up to Resources that declares them. */
    @Synchronized
    private fun cover(cls: Class<*>) {
        var c: Class<*>? = cls
        while (c != null && Resources::class.java.isAssignableFrom(c)) {
            if (covered.add(c)) {
                for (m in c.declaredMethods) {
                    val p = m.parameterTypes
                    if (p.contentEquals(arrayOf(Int::class.javaPrimitiveType))) {
                        when (m.name) {
                            "getString", "getText" -> Hooks.hook(m, title)
                            "getXml" -> Hooks.hook(m, icon)
                        }
                    } else if (m.name == "getDrawable" && p.contentEquals(arrayOf(Int::class.javaPrimitiveType, Resources.Theme::class.java))) {
                        Hooks.hook(m, drawable)
                    }
                }
            }
            if (c == Resources::class.java) break
            c = c.superclass
        }
    }

    private fun defaultState(cls: Class<*>): Method =
        cls.declaredMethods.first { it.name == "defaultState" && it.parameterCount == 0 && !it.isBridge }

    /** The first type argument of BaseGroupSettingsVM<Item, State>: the group's item enum. */
    private fun itemType(group: Class<*>): Class<*>? =
        ((group.genericSuperclass as? ParameterizedType)?.actualTypeArguments?.firstOrNull() as? Class<*>)
            ?.takeIf { it.isEnum }

    /** The top group's state with our row right below its header (or first, without one). */
    private fun withRow(state: Any?, row: Any): Any? {
        state ?: return null
        return runCatching {
            val items = state.javaClass.getMethod("getItems").invoke(state) as List<*>
            if (row in items) return state
            val list = ArrayList<Any?>(items)
            val header = (items.firstOrNull() as? Enum<*>)?.name == "SECTION_HEADER"
            list.add(if (header) 1 else 0, row)
            state.javaClass.getDeclaredConstructor(List::class.java)
                .apply { isAccessible = true }
                .newInstance(list)
        }.onFailure { Diary.e(id, "could not add the row", it) }.getOrDefault(state)
    }

    /** Gives the debug cell's state our icon and click handler, and learns its title. */
    private fun dress(state: Any?) {
        state ?: return
        runCatching {
            for (field in instanceFields(state.javaClass)) {
                val value = field.get(state)
                when {
                    field.type == Int::class.javaObjectType && value is Int -> titleRes = value
                    // eventSink (a tap on the row) and action (a tap on it in settings search)
                    field.type.name == "kotlin.jvm.functions.Function1" ||
                        field.type.name == "kotlin.jvm.functions.Function2" ->
                        field.set(state, onClick(field.type))
                    isVectorResource(field.type) -> glyph(field.type)?.let { field.set(state, it) }
                }
            }
        }.onFailure { Diary.e(id, "could not dress the row", it) }
    }

    /** TikTok's own Function1/Function2, implemented by a proxy that opens the mod's screen. */
    private fun onClick(function: Class<*>): Any = Proxy.newProxyInstance(
        function.classLoader,
        arrayOf(function),
    ) { proxy, method, args ->
        when (method.name) {
            "invoke" -> {
                val activity = args.orEmpty().firstNotNullOfOrNull(::activityOf) ?: env.currentActivity
                if (activity != null) RibaScreen.open(activity) else Diary.w(id, "clicked with no activity")
                kotlinUnit(function.classLoader)
            }
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "TikTok Riba entry"
            else -> null
        }
    }

    /** The argument is either a Context or a click event that carries one. */
    private fun activityOf(arg: Any?): Activity? {
        arg ?: return null
        val context = arg as? Context ?: instanceFields(arg.javaClass)
            .firstOrNull { Context::class.java.isAssignableFrom(it.type) }
            ?.get(arg) as? Context
        var c: Context? = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    private fun isVectorResource(type: Class<*>): Boolean =
        type.declaredConstructors.any { it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) } &&
            instanceFields(type).singleOrNull()?.type == Int::class.javaPrimitiveType

    private fun glyph(type: Class<*>): Any? {
        val res = env.target.glyphRes
        if (res == 0) return null
        return type.getDeclaredConstructor(Int::class.javaPrimitiveType).apply { isAccessible = true }.newInstance(res)
    }

    private fun kotlinUnit(loader: ClassLoader?): Any? = runCatching {
        val unit = Class.forName("kotlin.Unit", true, loader)
        unit.declaredFields.first { Modifier.isStatic(it.modifiers) && it.type == unit }
            .apply { isAccessible = true }.get(null)
    }.getOrNull()

    private fun instanceFields(cls: Class<*>): List<Field> =
        cls.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
}
