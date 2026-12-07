package app.riba.feature.system

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Keeps TikTok's share panel from crashing as it opens.
 *
 * Building the panel, TikTok moves the "danmaku" action to just after "save"
 * (anchor share.order): it notes where "save" is, takes "danmaku" out and puts
 * it back after the noted place. When "danmaku" stood before "save", the noted
 * place is one too far once it is out, and with "save" last that is past the
 * end of the list: IndexOutOfBoundsException. The danmaku experiment (in the
 * recommended preset) brings the action in. Before TikTok's move, this puts
 * "danmaku" after "save" itself, so TikTok finds nothing to move.
 */
object ShareOrderFix : Feature {
    override val id = "shareorder"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val (cls, name) = env.target.anchor("share.order")?.split('#', limit = 2)?.takeIf { it.size == 2 }
            ?: return false.also { Diary.w(id, "no share.order anchor") }
        val method = env.findClass(cls)?.declaredMethods?.firstOrNull { it.name == name && it.parameterTypes.contentEquals(arrayOf(List::class.java)) }
            ?: return false.also { Diary.w(id, "$cls#$name not found") }
        return Hooks.before(method) { call ->
            @Suppress("UNCHECKED_CAST")
            val list = call.args[0] as? MutableList<Any?> ?: return@before
            runCatching {
                val keys = list.map { item -> item?.let { runCatching { it.javaClass.getMethod("key").invoke(it) as? String }.getOrNull() } }
                val danmaku = keys.indexOf("danmaku")
                val save = keys.indexOf("save")
                if (danmaku in 0 until save) {
                    val item = list.removeAt(danmaku)
                    list.add(save, item) // "save" moved one up: right after it is its old index
                }
            }.onFailure { Diary.w(id, "could not reorder", it) }
        } != null
    }
}
