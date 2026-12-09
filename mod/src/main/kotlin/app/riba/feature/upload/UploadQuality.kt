package app.riba.feature.upload

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.feature.flags.AbFlags
import app.riba.hook.Hooks
import java.lang.reflect.Method
import org.json.JSONObject

/**
 * Your own videos leave the phone less compressed. TikTok re-encodes a video
 * before the upload unless its bitrate is under a threshold: with the switch on
 * the threshold is higher, so more videos go as they are, and the ones that are
 * re-encoded (edits, effects) get more bits. TikTok's server compresses them again.
 *
 * The numbers are TikTok's settings ([flags], applied by AbFlags). On phones it
 * has measured, TikTok takes them from its ByteBench strategies (real names)
 * instead, so those answers are raised too. How to encode comes as JSON (5 Mbit/s,
 * 8.5 in HD) that wins over the single numbers: [better] raises it. TikTok's own
 * settings for a slow network (ve_synthesis_settings_by_upload_speed) stay.
 */
object UploadQuality : Feature {
    override val id = "upload"

    /** Videos up to this many bits a second are uploaded as they are. */
    private const val AS_IS = 30_000_000

    /** Times TikTok's own bitrate when the phone's hardware encodes. */
    private const val BITRATE = 2f

    /** How much lower (better) the software encoder's CRF gets. */
    private const val CRF = 3.0

    private const val BENCH = "com.ss.android.ugc.aweme.property.bytebench."

    fun flags(): Map<String, Any> = if (!Prefs.uploadQuality) emptyMap() else mapOf(
        "bitrate_of_recode_threshold" to AS_IS,
        "high_quality_bitrate_of_recode_threshold" to AS_IS,
        "synthetic_video_bitrate" to BITRATE,
        "synthetic_video_maxrate" to AS_IS,
        // The software encoder's CRF: lower is better, TikTok's is 18.
        "synthetic_video_quality" to 14,
        "avtools_enable_hd_import_resolution" to true,
        "enable_high_quality_video" to true,
        "ve_synthesis_settings" to AbFlags.Change { better(it) },
        "high_quality_ve_synthesis_settings" to AbFlags.Change { better(it) },
    )

    /** TikTok's encoding JSON with twice the bitrate and a better CRF; anything else comes back as it is. */
    fun better(settings: Any?): Any? {
        if (settings !is String || !settings.startsWith("{")) return settings
        return runCatching {
            val all = JSONObject(settings)
            val compile = all.optJSONObject("compile") ?: return settings
            compile.optJSONObject("hw")?.let { hw ->
                val own = hw.optLong("bitrate")
                if (own > 0) hw.put("bitrate", (own * BITRATE).toLong())
            }
            compile.optJSONObject("sw")?.let { sw ->
                for (crf in listOf("crf", "bytevc1_crf")) {
                    val own = sw.optDouble(crf, 0.0)
                    if (own > CRF) if (sw.get(crf) is Int) sw.put(crf, (own - CRF).toInt()) else sw.put(crf, own - CRF)
                }
            }
            all.toString()
        }.onFailure { Diary.w(id, "encoding settings left as they are", it) }.getOrDefault(settings)
    }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        if (!Prefs.uploadQuality) return true
        val hooked = raise(env, "BitrateByteBenchStrategy", "syntheticVideoBitrate") { maxOf(it as Float, BITRATE) } +
            raise(env, "RecodeByteBenchStrategy", "recodeBitrateThreshold") { maxOf(it as Int, AS_IS) } +
            raise(env, "RecodeByteBenchStrategy", "hdRecodeBitrateThreshold") { maxOf(it as Int, AS_IS) } +
            listOf("compileExternalSettings", "hdCompileExternalSettings", "importExternalSettings").sumOf { json(env, it) } +
            raise(env, "FuncSwitchByteBenchStrategy", "enableImportHD") { true } +
            raise(env, "FuncSwitchByteBenchStrategy", "showHDButton") { true }
        Diary.i(id, "$hooked strategy answers raised")
        return hooked > 0
    }

    /** Only the object TikTok asks, which asks the implementation: raised in both, it would be four times the bitrate. */
    private fun json(env: Env, name: String): Int {
        val ask = answers(env, "ExternalSettingByteBenchStrategy", name).lastOrNull() ?: return 0
        return if (Hooks.after(ask) { call -> call.result = better(call.result) } != null) 1 else 0
    }

    private fun raise(env: Env, strategy: String, name: String, better: (Any) -> Any): Int =
        answers(env, strategy, name).count { m ->
            Hooks.after(m) { call -> call.result?.let { call.result = better(it) } } != null
        }

    /**
     * Where TikTok asks for [name]: the strategy's generated implementation, and
     * the object kept in a static field of the interface the strategy extends.
     */
    private fun answers(env: Env, strategy: String, name: String): List<Method> {
        val type = env.findClass(BENCH + strategy) ?: return emptyList()
        val kept = type.interfaces.flatMap { it.declaredFields.toList() }.map { it.type }
        return (listOfNotNull(env.findClass("$BENCH$strategy\$\$Imp")) + kept).distinct().filterNot { it.isInterface || it.isPrimitive }
            .mapNotNull { cls -> runCatching { cls.getDeclaredMethod(name) }.getOrNull() }
    }
}
