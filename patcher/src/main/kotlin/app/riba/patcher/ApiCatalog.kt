package app.riba.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.AnnotationVisibility
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.BooleanEncodedValue
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

/**
 * Test tools: every HTTP API TikTok's code declares, as its retrofit interfaces
 * describe it, written to assets/riba/apis.json for the mod's API list.
 *
 * TikTok's retrofit (com.bytedance.retrofit2) has its annotations obfuscated, so
 * which one is @GET and which @Query is worked out from the dex itself:
 *  - HTTP methods: RequestFactory.parseAnnotations checks the method annotations
 *    one after another, `instance-of` then the verb as a string ("GET", "POST"...);
 *  - TTNet's own INetworkApi (real names) shows @Url, @QueryMap, @FieldMap,
 *    @Body, @HeaderList, @PartMap, @MaxLength and the encodings by position;
 *  - the remaining parameter annotations by their shape and use: @Header has
 *    only value(), @Part has encoding(), @Path names appear as {name} in the
 *    path, @Field only ever sits in form methods, the rest is @Query.
 */
class ApiCatalog {
    private class Anno(val type: String, val values: Map<String, EncodedValue>) {
        fun string(name: String) = (values[name] as? StringEncodedValue)?.value
        fun strings(name: String) = (values[name] as? ArrayEncodedValue)?.value?.mapNotNull { (it as? StringEncodedValue)?.value }
    }

    private class RawMethod(
        val owner: String,
        val name: String,
        val annos: List<Anno>,
        val params: List<List<Anno>>,
        val paramTypes: List<String>,
        val returnType: String,
        val signature: String?,
    )

    private val methods = mutableListOf<RawMethod>()
    private val verbs = HashMap<String, String>()
    private var networkApi: Map<String, RawMethod> = emptyMap()
    /** Every annotation type's own members: value(), encode(), encoding()... (instances carry only what differs from the default). */
    private val annoMembers = HashMap<String, Set<String>>()

    /** Called for every class of TikTok's dex, in any order. */
    fun visit(cls: ClassDef) {
        if (cls.type == REQUEST_FACTORY) readVerbs(cls)
        if (cls.type == DEPEND_ADAPTER) readSigner(cls)
        if (AccessFlags.ANNOTATION.isSet(cls.accessFlags)) annoMembers[cls.type] = cls.methods.map { it.name }.toSet()
        if (AccessFlags.INTERFACE.isSet(cls.accessFlags).not()) return
        val found = mutableListOf<RawMethod>()
        for (m in cls.methods) {
            val annos = runtime(m.annotations)
            if (annos.isEmpty()) continue
            found += RawMethod(
                owner = cls.type,
                name = m.name,
                annos = annos,
                params = m.parameters.map { runtime(it.annotations) },
                paramTypes = m.parameterTypes.map { it.toString() },
                returnType = m.returnType,
                signature = signatureOf(m.annotations),
            )
        }
        if (cls.type == NETWORK_API) networkApi = found.associateBy { it.name }
        methods += found
    }

    private fun runtime(annos: Set<Annotation>) = annos
        .filter { it.visibility == AnnotationVisibility.RUNTIME }
        .map { a -> Anno(a.type, a.elements.associate { it.name to it.value }) }

    private fun signatureOf(annos: Set<Annotation>): String? = annos.firstOrNull { it.type == "Ldalvik/annotation/Signature;" }
        ?.elements?.firstOrNull { it.name == "value" }?.value
        ?.let { v -> (v as? ArrayEncodedValue)?.value?.joinToString("") { (it as? StringEncodedValue)?.value.orEmpty() } }

    /**
     * In the parser, each branch casts the annotation, reads its value() and
     * hands it to the builder together with the verb: `check-cast vA, Lsome/Anno;`,
     * then `invoke-virtual {builder, vVerb, vValue, vBody}, ->(String, String, boolean)V`.
     * The verbs are loaded into registers once, before the loop.
     */
    private fun readVerbs(cls: ClassDef) {
        val parse = cls.methods.firstOrNull { it.name == "parseAnnotations" } ?: return
        val code = parse.implementation?.instructions?.toList() ?: return
        val strings = HashMap<Int, String>()
        var cast: String? = null
        for (insn in code) {
            when (insn.opcode) {
                Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> {
                    val s = ((insn as ReferenceInstruction).reference as? StringReference)?.string ?: continue
                    strings[(insn as OneRegisterInstruction).registerA] = s
                }
                Opcode.CHECK_CAST -> cast = ((insn as ReferenceInstruction).reference as? TypeReference)?.type
                Opcode.INVOKE_VIRTUAL -> {
                    val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: continue
                    if (ref.parameterTypes.map { it.toString() } != listOf(STRING, STRING, "Z") || ref.returnType != "V") continue
                    val verb = strings[(insn as Instruction35c).registerD]
                    if (cast != null && verb in VERBS) verbs.putIfAbsent(cast!!, verb!!)
                }
                else -> {}
            }
        }
    }

    /** Where the security SDK's Java signer is kept: the static field onCallToAddSecurityFactor reads (`sget-object`). */
    private var signer: String? = null

    private fun readSigner(cls: ClassDef) {
        val m = cls.methods.firstOrNull { it.name == "onCallToAddSecurityFactor" } ?: return
        val ref = m.implementation?.instructions?.firstNotNullOfOrNull { insn ->
            if (insn.opcode == Opcode.SGET_OBJECT) (insn as ReferenceInstruction).reference as? FieldReference else null
        } ?: return
        signer = "${javaName(ref.definingClass)}#${ref.name}"
    }

    class Result(val json: String, val count: Int, val note: String)

    fun finish(tiktokVersion: String): Result {
        // Without the parser's verbs, INetworkApi still shows @GET and @POST.
        if (verbs.isEmpty()) {
            networkApi["doGet"]?.annos?.singleOrNull()?.let { verbs[it.type] = "GET" }
            networkApi["postBody"]?.annos?.singleOrNull()?.let { verbs[it.type] = "POST" }
        }
        val methodKinds = HashMap<String, String>()
        fun otherAnno(method: String) = networkApi[method]?.annos?.firstOrNull { it.type !in verbs }?.type
        otherAnno("doPost")?.let { methodKinds[it] = "form" }
        otherAnno("postMultiPart")?.let { methodKinds[it] = "multipart" }
        otherAnno("downloadFile")?.let { methodKinds[it] = "streaming" }

        val paramKinds = HashMap<String, String>()
        fun learn(method: String, vararg kinds: String?) {
            val m = networkApi[method] ?: return
            m.params.forEachIndexed { i, annos -> kinds.getOrNull(i)?.let { k -> annos.firstOrNull()?.let { paramKinds.putIfAbsent(it.type, k) } } }
        }
        learn("doGet", "commonparam", "maxlength", "url", "querymap", "headerlist", "extra")
        learn("doPost", "maxlength", "url", "querymap", "fieldmap", "headerlist", "extra")
        learn("postBody", "maxlength", "url", "querymap", "body", "headerlist")
        learn("postMultiPart", "maxlength", "url", "querymap", "partmap", "headerlist")

        val apis = methods.filter { m -> m.annos.count { it.type in verbs } == 1 }
        classifyUnknown(apis, verbs, paramKinds)
        learnFormMarkers(apis, verbs, methodKinds, paramKinds)
        val continuation = continuationOf(apis) ?: CONTINUATION

        val out = StringBuilder()
        out.append("{\"v\":1,\"tiktok\":").append(q(tiktokVersion))
        signer?.let { out.append(",\"signer\":").append(q(it)) }
        out.append(",\"apis\":[")
        apis.sortedWith(compareBy({ pathOf(it, verbs) ?: "" }, { it.owner }, { it.name })).forEachIndexed { i, m ->
            if (i > 0) out.append(',')
            val verbAnno = m.annos.first { it.type in verbs }
            out.append("{\"c\":").append(q(javaName(m.owner)))
                .append(",\"m\":").append(q(m.name))
                .append(",\"h\":").append(q(verbs.getValue(verbAnno.type)))
                .append(",\"p\":").append(q(verbAnno.string("value").orEmpty()))
            val kinds = m.annos.mapNotNull { methodKinds[it.type] }
            if (kinds.isNotEmpty()) out.append(",\"e\":").append(q(kinds.joinToString(",")))
            val headers = m.annos.filter { it.type !in verbs && it.type !in methodKinds }.firstNotNullOfOrNull { it.strings("value") }
            if (!headers.isNullOrEmpty()) out.append(",\"hd\":[").append(headers.joinToString(",") { q(it) }).append(']')
            out.append(",\"a\":[")
            m.params.forEachIndexed { pi, annos ->
                if (pi > 0) out.append(',')
                val a = annos.firstOrNull { it.type in paramKinds }
                out.append("{\"k\":").append(q(a?.let { paramKinds[it.type] } ?: if (m.paramTypes[pi] == continuation) "continuation" else "other"))
                a?.string("value")?.takeIf { it.isNotEmpty() }?.let { out.append(",\"n\":").append(q(it)) }
                out.append(",\"t\":").append(q(simpleType(m.paramTypes[pi]))).append('}')
            }
            out.append(']')
            val suspend = m.paramTypes.lastOrNull() == continuation
            val returns = if (suspend) "suspend" else simpleType(m.returnType)
            out.append(",\"r\":").append(q(returns))
            modelOf(m.signature, if (suspend) continuation else null)?.takeIf { it != returns }?.let { out.append(",\"o\":").append(q(it)) }
            out.append('}')
        }
        out.append("]}")
        val note = "signer ${signer ?: "not found"}, ${apis.size} methods, ${verbs.size} verb annotations, ${paramKinds.size} parameter annotations"
        return Result(out.toString(), apis.size, note)
    }

    /**
     * Parameter annotations INetworkApi does not show, by shape: value() alone
     * is @Header; with encoding() @Part; with encode()/encoded() it is @Path
     * when every name is a {block} of its path, @Field when it never appears in
     * a method without a body (retrofit refuses that), @Query otherwise.
     * Retrofit's own annotations (encoded(), not encode()) are there too.
     */
    private fun classifyUnknown(apis: List<RawMethod>, verbs: Map<String, String>, kinds: MutableMap<String, String>) {
        class Use(var total: Int = 0, var inPath: Int = 0, var bodyless: Int = 0)
        val uses = HashMap<String, Use>()
        for (m in apis) {
            val path = pathOf(m, verbs).orEmpty()
            val bodyless = verbOf(m, verbs) in BODYLESS
            for (annos in m.params) for (a in annos) {
                if (a.type in kinds) continue
                val u = uses.getOrPut(a.type) { Use() }
                u.total++
                val name = a.string("value")
                if (name != null && path.contains("{$name}")) u.inPath++
                if (bodyless) u.bodyless++
            }
        }
        for ((type, u) in uses) {
            val members = annoMembers[type] ?: continue
            if ("value" !in members) continue
            kinds[type] = when {
                "encoding" in members -> "part"
                members == setOf("value") && u.inPath == 0 -> "header"
                u.inPath == u.total -> "path"
                u.bodyless == 0 -> "field"
                else -> "query"
            }
        }
    }

    /** Marker annotations that sit on the methods with @Field (retrofit's own @FormUrlEncoded beside TTNet's). */
    private fun learnFormMarkers(apis: List<RawMethod>, verbs: Map<String, String>, methodKinds: MutableMap<String, String>, paramKinds: Map<String, String>) {
        val counts = HashMap<String, Int>()
        for (m in apis) {
            if (m.params.none { annos -> annos.any { paramKinds[it.type] == "field" } }) continue
            if (m.annos.any { methodKinds[it.type] == "form" }) continue
            for (a in m.annos) if (a.type !in verbs && a.type !in methodKinds && annoMembers[a.type]?.isEmpty() == true) counts.merge(a.type, 1, Int::plus)
        }
        counts.maxByOrNull { it.value }?.let { methodKinds[it.key] = "form" }
    }

    /**
     * Kotlin's Continuation is obfuscated too: it is the type that most often
     * ends, unannotated, the parameters of a method answering Object.
     */
    private fun continuationOf(apis: List<RawMethod>): String? = apis
        .filter { it.returnType == "Ljava/lang/Object;" && it.params.isNotEmpty() && it.params.last().isEmpty() }
        .groupingBy { it.paramTypes.last() }.eachCount()
        .maxByOrNull { it.value }?.key

    private fun verbOf(m: RawMethod, verbs: Map<String, String>) = m.annos.firstNotNullOfOrNull { verbs[it.type] }

    private fun pathOf(m: RawMethod, verbs: Map<String, String>) = m.annos.firstOrNull { it.type in verbs }?.string("value")

    /** The model a call answers with: the last non-JDK class in its generic signature. */
    private fun modelOf(signature: String?, continuation: String?): String? {
        val s = if (continuation != null) signature?.substringAfterLast(continuation.removeSuffix(";") + "<", "") else signature?.substringAfter(")", "")
        if (s.isNullOrEmpty()) return null
        return Regex("L([\\w/$]+)[;<]").findAll(s).map { it.groupValues[1] }
            .filterNot { it.startsWith("java/") || it.startsWith("kotlin/") }
            .lastOrNull()?.replace('/', '.')
    }

    private fun simpleType(desc: String): String = when {
        desc.startsWith("[") -> simpleType(desc.substring(1)) + "[]"
        desc.startsWith("L") -> javaName(desc)
        else -> PRIMITIVES[desc] ?: desc
    }

    private fun javaName(type: String) = type.removePrefix("L").removeSuffix(";").replace('/', '.')

    private fun q(s: String): String {
        val b = StringBuilder(s.length + 2).append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c < ' ' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        return b.append('"').toString()
    }

    companion object {
        const val FILE = "assets/riba/apis.json"
        private const val REQUEST_FACTORY = "Lcom/bytedance/retrofit2/RequestFactory;"
        private const val NETWORK_API = "Lcom/bytedance/ttnet/INetworkApi;"
        private const val DEPEND_ADAPTER = "Lcom/bytedance/ttnet/cronet/AbsCronetDependAdapter;"
        private const val STRING = "Ljava/lang/String;"
        private const val CONTINUATION = "Lkotlin/coroutines/Continuation;"
        private val BODYLESS = setOf("GET", "HEAD", "DELETE", "OPTIONS")
        private val VERBS = setOf("GET", "POST", "PUT", "DELETE", "HEAD", "PATCH", "OPTIONS")
        private val PRIMITIVES = mapOf("Z" to "boolean", "I" to "int", "J" to "long", "F" to "float", "D" to "double", "B" to "byte", "S" to "short", "C" to "char", "V" to "void")
    }
}
