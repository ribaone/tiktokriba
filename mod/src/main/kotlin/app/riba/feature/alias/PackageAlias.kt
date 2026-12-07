package app.riba.feature.alias

import android.content.res.Resources
import android.net.Uri
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import app.riba.hook.MethodHook
import java.lang.reflect.Method

/**
 * Keeps a renamed build (patched with -Ppackage=...) working with TikTok code
 * that names TikTok's original package, authorities or permissions literally.
 *
 * The patcher renamed them in the manifest; here every question that carries
 * one of the old names is asked with the new one instead:
 *  - PackageManager lookups of the original package name;
 *  - content provider lookups and content:// Uris by old authority;
 *  - permission checks of the renamed permissions;
 *  - Resources.getIdentifier: the resource table still calls its package by
 *    the original name, so lookups by the new name are turned back.
 *
 * In a build that keeps TikTok's package this does nothing at all.
 */
object PackageAlias : Feature {
    override val id = "alias"

    private const val PACKAGE_MANAGER_LOOKUPS = "getPackageInfo getApplicationInfo getLaunchIntentForPackage " +
        "getLeanbackLaunchIntentForPackage getPackageUid getPackageGids getInstallerPackageName getInstallSourceInfo " +
        "getApplicationEnabledSetting getResourcesForApplication getApplicationIcon getApplicationBanner " +
        "getApplicationLogo checkSignatures hasSigningCertificate getTargetSdkVersion isPackageSuspended checkPermission"

    private fun renamed(env: Env) = env.target.originalPackage.let { it != null && it != env.base.packageName }

    override fun required(env: Env) = renamed(env)

    override fun install(env: Env): Boolean {
        if (!renamed(env)) return true
        val original = env.target.originalPackage!!
        val actual = env.base.packageName

        val authorities = env.target.authorityAliases
        val permissions = env.target.permissionAliases
        fun swap(value: Any?): Any? = when (value) {
            original -> actual
            is String -> permissions[value] ?: authorities[value] ?: value
            else -> value
        }
        val swapStrings = object : MethodHook() {
            override fun before(call: HookCall) {
                for (i in call.args.indices) if (call.args[i] is String) call.args[i] = swap(call.args[i])
            }
        }

        var hooks = 0
        // PackageManager: the concrete class behind context.getPackageManager().
        val pm = env.base.packageManager.javaClass
        val lookups = PACKAGE_MANAGER_LOOKUPS.split(' ').toSet()
        hooks += pm.declaredMethods.count { it.name in lookups && takesString(it) && Hooks.hook(it, swapStrings) != null }
        hooks += pm.declaredMethods.count { it.name == "resolveContentProvider" && Hooks.hook(it, swapStrings) != null }

        // Provider lookups by authority (ContentResolver -> ActivityThread).
        val resolver = env.base.contentResolver.javaClass
        val acquire = setOf("acquireProvider", "acquireExistingProvider", "acquireUnstableProvider")
        hooks += resolver.declaredMethods.count { it.name in acquire && takesString(it) && Hooks.hook(it, swapStrings) != null }

        // content:// Uris TikTok builds from a literal authority (FileProvider does).
        Hooks.hook(Uri.Builder::class.java.getMethod("authority", String::class.java), swapStrings)?.let { hooks++ }

        // Permission checks by name.
        val context = env.base.javaClass
        val checks = setOf("checkPermission", "checkSelfPermission", "checkCallingOrSelfPermission", "enforcePermission")
        hooks += context.declaredMethods.count { it.name in checks && takesString(it) && Hooks.hook(it, swapStrings) != null }

        // Resources: the table's package is still the original one.
        Hooks.before(
            Resources::class.java.getMethod("getIdentifier", String::class.java, String::class.java, String::class.java),
        ) { call ->
            val name = call.args[0] as? String
            if (name != null && name.startsWith("$actual:")) call.args[0] = original + name.substring(actual.length)
            if (call.args[2] == actual) call.args[2] = original
        }?.let { hooks++ }

        Diary.i(id, "running as $actual for $original: ${authorities.size} authorities, ${permissions.size} permissions, $hooks hooks")
        return hooks > 0
    }

    private fun takesString(m: Method) = m.parameterTypes.any { it == String::class.java }
}
