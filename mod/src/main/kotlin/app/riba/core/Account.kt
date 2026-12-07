package app.riba.core

/**
 * The signed-in TikTok account, through TikTok's own account service:
 * IAccountService (from its service registry) -> AccountUserService ->
 * getCurUser(), all real names.
 */
object Account {
    private const val REGISTRY = "com.ss.android.ugc.aweme.framework.services.PluggableExtentionKt"
    private const val ACCOUNT_SERVICE = "com.ss.android.ugc.aweme.IAccountService"
    private const val USER_SERVICE = "com.ss.android.ugc.aweme.AccountUserService"

    /** The signed-in User, or null. */
    fun user(env: Env): Any? = runCatching {
        val service = env.findClass(ACCOUNT_SERVICE) ?: return null
        val userService = env.findClass(USER_SERVICE) ?: return null
        val registry = env.findClass(REGISTRY)!!.getMethod("pluggableSpi", Class::class.java)
        val account = registry.invoke(null, service) ?: return null
        val users = service.methods.firstOrNull { it.returnType == userService && it.parameterTypes.isEmpty() } ?: return null
        val holder = users.invoke(account) ?: return null
        holder.javaClass.getMethod("getCurUser").invoke(holder)
    }.getOrNull()

    /** The signed-in account's numeric user id, or null when nobody is signed in. */
    fun uid(env: Env): String? = (Reflect.call(user(env), "getUid") as? String)?.takeIf { it.isNotBlank() && it != "0" }

    /** The signed-in account's avatar, smallest first (it is shown small). */
    fun avatarUrls(env: Env): List<String> {
        val user = user(env) ?: return emptyList()
        return listOf("getAvatarThumb", "getAvatarMedium", "getAvatarLarger")
            .flatMap { (Reflect.call(Reflect.call(user, it), "getUrlList") as? List<*>).orEmpty() }
            .filterIsInstance<String>().filter { it.startsWith("http") }
    }
}
