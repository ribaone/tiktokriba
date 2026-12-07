package app.riba.feature.server

import app.riba.core.Env
import app.riba.core.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Leaving and deleting a comment as the signed-in account, through TikTok's
 * own comment API, the way TikTok's app does it: the request carries the
 * account's session like any other TikTok request.
 *
 * The service is InteractionApiService (a real name), a Retrofit-style API with
 * publishComment (a real name, POST /aweme/v1/comment/publish/) and a delete
 * (POST /aweme/v1/comment/delete/, obfuscated: found by its path annotation,
 * else as the only other method that takes just a String). Both hand back an
 * RxJava Observable; its blockingFirst (obfuscated) waits for the answer, so
 * call these off the main thread.
 */
internal object TikTokComments {
    private const val SERVICE = "com.ss.android.ugc.now.interaction.api.InteractionApiService"

    private class Api(val service: Any, val publish: Method, val delete: Method)

    @Volatile private var api: Api? = null

    private fun api(env: Env): Api {
        api?.let { return it }
        val type = env.findClass(SERVICE) ?: error("no $SERVICE")
        val service = type.declaredFields.firstOrNull { Modifier.isStatic(it.modifiers) && it.type == type }
            ?.apply { isAccessible = true }?.get(null)
            ?: type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val publish = type.getMethod(
            "publishComment", String::class.java, String::class.java, String::class.java, String::class.java,
            String::class.java, Int::class.javaPrimitiveType
        )
        val single = type.declaredMethods.filter {
            !Modifier.isStatic(it.modifiers) && it.parameterTypes.contentEquals(arrayOf(String::class.java)) &&
                it.name != publish.name && !it.returnType.isPrimitive && it.returnType != String::class.java
        }
        val delete = single.firstOrNull { m -> m.annotations.any { "/comment/delete/" in it.toString() } }
            ?: single.singleOrNull()
            ?: error("no comment delete among ${single.map { it.name }}")
        return Api(service, publish, delete.apply { isAccessible = true }).also { api = it }
    }

    /** Leaves [text] under video [aweme]; the new comment's id. Throws when TikTok refuses. */
    fun publish(env: Env, aweme: String, text: String): String {
        val api = api(env)
        val response = first(api.publish.invoke(api.service, aweme, text, "[]", null, null, 1))
        status(response)?.let { if (it != 0) error("TikTok refused the comment: $it ${message(response)}") }
        val comment = Reflect.field(response, "comment")?.get(response) ?: error("no comment in the answer")
        return (Reflect.call(comment, "getCid") as? String)?.takeIf { it.isNotEmpty() } ?: error("no comment id")
    }

    /** Deletes comment [cid] of this account. Throws when TikTok refuses. */
    fun delete(env: Env, cid: String) {
        val api = api(env)
        val response = first(api.delete.invoke(api.service, cid))
        status(response)?.let { if (it != 0) error("TikTok did not delete the comment: $it ${message(response)}") }
    }

    private fun status(response: Any) = Reflect.field(response, "status_code")?.get(response) as? Int

    private fun message(response: Any) = Reflect.field(response, "status_msg")?.get(response) as? String ?: ""

    /** The Observable's first item, waited for (RxJava's blockingFirst, obfuscated). */
    private fun first(observable: Any?): Any {
        observable ?: error("no request")
        val waits = observable.javaClass.methods.filter {
            it.parameterTypes.isEmpty() && it.returnType == Any::class.java && !Modifier.isStatic(it.modifiers)
        }
        val wait = waits.firstOrNull { it.name == "blockingFirst" } ?: waits.firstOrNull { it.name == "LIZLLL" } ?: waits.firstOrNull()
            ?: error("no way to wait on ${observable.javaClass.name}")
        return wait.invoke(observable) ?: error("no answer")
    }
}
