package app.riba.feature.system

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
import android.media.MediaDrm
import android.os.Process
import android.provider.Settings
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.io.File
import java.security.SecureRandom

/**
 * What TikTok can tell this phone apart by, made the mod's own:
 *  - Android ID (Settings.Secure "android_id"): a random 16-hex-digit value,
 *    kept until the user asks for a new one;
 *  - the DRM device id (MediaDrm "deviceUniqueId"), which device SDKs also read:
 *    random bytes, kept the same way.
 *
 * TikTok registers a device once and keeps its device id in many of its own
 * stores, so new ids only make a new device after TikTok's data is gone. "New
 * device" therefore draws new ids and asks for a reset; on the next start, before
 * any TikTok code runs, TikTok's data is deleted (the mod's settings and diary
 * stay) and TikTok registers itself as a new phone. That signs the user out.
 */
object DeviceIdentity : Feature {
    override val id = "device"

    override fun wants(env: Env) = true

    /** True while TikTok runs with ids of the mod's. */
    val active: Boolean get() = Prefs.spoofIds && Prefs.androidId.isNotEmpty()

    override fun install(env: Env): Boolean {
        if (Prefs.resetPending) reset(env)
        if (!active) return true
        val androidId = Prefs.androidId
        var hooked = 0
        // getString and getStringForUser: either may be what an SDK calls.
        Settings.Secure::class.java.declaredMethods
            .filter { (it.name == "getString" || it.name == "getStringForUser") && it.parameterTypes.firstOrNull() == ContentResolver::class.java }
            .forEach { m ->
                if (Hooks.after(m) { call -> if (call.args[1] == Settings.Secure.ANDROID_ID) call.result = androidId } != null) hooked++
            }
        runCatching { MediaDrm::class.java.getMethod("getPropertyByteArray", String::class.java) }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    if (call.args[0] == MediaDrm.PROPERTY_DEVICE_UNIQUE_ID) call.result = hex(Prefs.drmId)
                } != null) hooked++
        }
        if (env.isMainProcess) Diary.i(id, "own Android ID and DRM id, $hooked hooks")
        return hooked > 0
    }

    /** Turns the mod's ids on, drawing them the first time. */
    fun enable() {
        if (Prefs.androidId.isEmpty()) newIds()
        Prefs.spoofIds = true
    }

    /** New ids, and TikTok's data deleted on the next start; the caller restarts TikTok. */
    fun newDevice(context: Context) {
        newIds()
        Prefs.spoofIds = true
        Prefs.resetPending = true
        // TikTok's other processes would keep writing the old identity back.
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.runningAppProcesses.orEmpty().filter { it.pid != Process.myPid() }.forEach { Process.killProcess(it.pid) }
    }

    private fun newIds() {
        val random = SecureRandom()
        Prefs.androidId = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        Prefs.drmId = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { i -> text.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    /** Deletes TikTok's data, keeping the mod's settings and diary. Runs before TikTok's code. */
    private fun reset(env: Env) {
        Prefs.resetPending = false
        if (!env.isMainProcess) return
        val data = File(env.base.applicationInfo.dataDir)
        val keep = setOf(
            File(data, "shared_prefs/riba_settings.xml").path,
            File(data, "files/riba").path,
        )
        var removed = 0
        data.listFiles().orEmpty().filter { it.name != "lib" }.forEach { removed += wipe(it, keep) }
        env.base.getExternalFilesDir(null)?.parentFile?.let { removed += wipe(it, keep) }
        Diary.i(id, "TikTok's data reset for a new device ($removed files)")
    }

    /** Deletes [file] and what is under it, except the paths in [keep] and what holds them. */
    private fun wipe(file: File, keep: Set<String>): Int {
        if (file.path in keep) return 0
        if (keep.any { it.startsWith(file.path + "/") }) {
            return file.listFiles().orEmpty().sumOf { wipe(it, keep) }
        }
        return delete(file)
    }

    /** Deletes [file]; a link is removed as a link, never followed out of TikTok's folders. */
    private fun delete(file: File): Int {
        val link = runCatching { file.canonicalPath != file.absolutePath }.getOrDefault(true)
        var n = 0
        if (!link && file.isDirectory) file.listFiles().orEmpty().forEach { n += delete(it) }
        if (file.delete()) n++
        return n
    }
}
