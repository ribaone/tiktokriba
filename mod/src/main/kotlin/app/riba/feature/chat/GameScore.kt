package app.riba.feature.chat

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * The chat games (Flap Friends, Stack High, Emoji Ski...) tell the chat the score you choose.
 *
 * A game is a web page. When you leave it, it hands its best score to TikTok's
 * bridge method "sendGameScoreToFriend" (anchor "game.score"), which submits it
 * and the chat gets its "You played..." line. The method's handle() (a real name)
 * gets the same parameters with another getScore() (also real). A game left with
 * no points is passed on as it is, so opening one by accident sends nothing made up.
 */
object GameScore : Feature {
    override val id = "games"

    /** The server takes the score as a float, which is exact up to 16 777 216. */
    const val MAX = 9_999_999

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val handle = env.target.anchor("game.score")?.let(env::findClass)
            ?.declaredMethods?.firstOrNull { it.name == "handle" && it.parameterTypes.size == 3 && !it.isBridge }
        if (handle == null) {
            Diary.w(id, "no game score method (anchor game.score)")
            return false
        }
        return Hooks.before(handle) { call ->
            val score = Prefs.gameScore
            val params = call.args[0]
            if (score > 0 && params != null) {
                withScore(params, score)?.let {
                    call.args[0] = it
                    Diary.i(id, "the game's score goes to the chat as $score")
                }
            }
        } != null
    }

    /** [params] with [score] for its score; null if the game had none. */
    internal fun withScore(params: Any, score: Int): Any? {
        val type = interfacesOf(params.javaClass).firstOrNull { i -> i.methods.any { it.name == "getScore" && it.parameterTypes.isEmpty() } }
        if (type == null) {
            Diary.w(id, "the game's parameters have no score")
            return null
        }
        val real = type.getMethod("getScore").invoke(params) as? Number
        if (real == null || real.toDouble() <= 0.0) return null
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, m, args ->
            when {
                m.name == "getScore" && m.parameterTypes.isEmpty() -> score
                m.name == "equals" && m.parameterTypes.size == 1 -> proxy === args?.getOrNull(0)
                else -> try {
                    m.invoke(params, *(args ?: emptyArray()))
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        }
    }

    private fun interfacesOf(cls: Class<*>): List<Class<*>> =
        generateSequence<Class<*>>(cls) { it.superclass }.flatMap { it.interfaces.asSequence() }.toList()
}
