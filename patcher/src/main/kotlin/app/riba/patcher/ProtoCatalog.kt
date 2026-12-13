package app.riba.patcher

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

/**
 * Test tools: the protobuf models in TikTok's code (Wire messages), their
 * fields by tag, written to assets/riba/protos.json. The realtime monitor
 * matches a packet's structure against them to name its message and fields,
 * then decodes it with the model's own ADAPTER.
 *
 * Tags come from @WireField where it is kept, otherwise from the adapter's
 * code: `encodedSizeWithTag(tag, message.field)` / `encodeWithTag(writer, tag,
 * message.field)` pair each tag with the field it writes.
 */
class ProtoCatalog {
    private class Field(val name: String, val type: String, val generic: String?)

    /** Message class → its instance fields. */
    private val fields = HashMap<String, Map<String, Field>>()
    private val supers = HashMap<String, String?>()
    /** Message class → tag → field name. */
    private val tags = HashMap<String, MutableMap<Int, String>>()
    private val enums = HashSet<String>()
    /** Real message names, kept by Wire's toString ("Response{") even where the class is renamed. */
    private val names = HashMap<String, String>()
    /** IM's command enum: the Wire enum naming SEND_MESSAGE. */
    private var imCmd: String? = null

    fun visit(cls: ClassDef) {
        supers[cls.type] = cls.superclass
        if (cls.superclass == "Ljava/lang/Enum;") {
            enums += cls.type
            if (WIRE_ENUM in cls.interfaces && imCmd == null) {
                val clinit = cls.methods.firstOrNull { it.name == "<clinit>" }
                val names = clinit?.implementation?.instructions?.mapNotNull {
                    ((it as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string
                }.orEmpty()
                if ("SEND_MESSAGE" in names && "NEW_MSG_NOTIFY" in names) imCmd = cls.type
            }
        }
        val own = cls.instanceFields.associate { f ->
            f.name to Field(f.name, f.type, signatureOf(f.annotations))
        }
        if (own.isNotEmpty()) fields[cls.type] = own
        // @WireField(tag = …) on the fields.
        for (f in cls.instanceFields) {
            val wire = f.annotations.firstOrNull { it.type == WIRE_FIELD } ?: continue
            val tag = (wire.elements.firstOrNull { it.name == "tag" }?.value as? IntEncodedValue)?.value ?: continue
            tags.getOrPut(cls.type) { HashMap() }[tag] = f.name
        }
        cls.methods.firstOrNull { it.name == "toString" && it.parameterTypes.isEmpty() }?.implementation?.instructions?.firstNotNullOfOrNull {
            ((it as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string
                ?.takeIf { s -> s.length > 1 && s.endsWith("{") && s.dropLast(1).all { c -> c.isLetterOrDigit() || c == '_' } }
        }?.let { names[cls.type] = it.dropLast(1) }
        // Adapter code.
        for (m in cls.methods) {
            val insns = m.implementation?.instructions ?: continue
            val ints = HashMap<Int, Int>()
            val gets = HashMap<Int, FieldReference>()
            for (insn in insns) {
                when (insn.opcode) {
                    Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST ->
                        ints[(insn as OneRegisterInstruction).registerA] = (insn as NarrowLiteralInstruction).narrowLiteral
                    Opcode.IGET_OBJECT, Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_BOOLEAN ->
                        ((insn as ReferenceInstruction).reference as? FieldReference)?.let { gets[(insn as OneRegisterInstruction).registerA] = it }
                    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE -> {
                        val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: continue
                        if (ref.definingClass != PROTO_ADAPTER) continue
                        val regs = when (insn) {
                            is Instruction35c -> listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                            is Instruction3rc -> (0 until insn.registerCount).map { insn.startRegister + it }
                            else -> continue
                        }
                        val (tagReg, valueReg) = when {
                            ref.name == "encodedSizeWithTag" && ref.parameterTypes.size == 2 -> regs[1] to regs[2]
                            ref.name == "encodeWithTag" && ref.parameterTypes.size == 3 -> regs[2] to regs[3]
                            else -> continue
                        }
                        val tag = ints[tagReg] ?: continue
                        val field = gets[valueReg] ?: continue
                        tags.getOrPut(field.definingClass) { HashMap() }.putIfAbsent(tag, field.name)
                    }
                    else -> {
                        // Any other write to a register forgets what it held.
                        (insn as? OneRegisterInstruction)?.registerA?.let { r -> ints.remove(r); gets.remove(r) }
                    }
                }
            }
        }
    }

    class Result(val json: String, val count: Int, val note: String)

    fun finish(): Result {
        val out = StringBuilder("{")
        var count = 0
        var first = true
        for ((cls, byTag) in tags.entries.sortedBy { it.key }) {
            if (!isMessage(cls)) continue
            val own = allFields(cls)
            val list = byTag.entries.sortedBy { it.key }.mapNotNull { (tag, name) ->
                val f = own[name] ?: return@mapNotNull null
                Triple(tag, name, kind(f))
            }
            if (list.isEmpty()) continue
            if (!first) out.append(',')
            first = false
            count++
            out.append('"').append(javaName(cls)).append("\":[")
            list.forEachIndexed { i, (tag, name, k) ->
                if (i > 0) out.append(',')
                out.append('[').append(tag).append(",\"").append(name).append("\",\"").append(k.first).append('"')
                k.second?.let { out.append(",\"").append(javaName(it)).append('"') }
                out.append(']')
            }
            out.append(']')
        }
        imCmd?.let { out.append(if (first) "" else ",").append("\"@imcmd\":\"").append(javaName(it)).append('"') }
        out.append(",\"@names\":{")
        names.entries.filter { (cls, n) -> cls in tags && javaName(cls).substringAfterLast('.') != n }.forEachIndexed { i, (cls, n) ->
            if (i > 0) out.append(',')
            out.append('"').append(javaName(cls)).append("\":\"").append(n).append('"')
        }
        out.append('}')
        out.append('}')
        return Result(out.toString(), count, "protobuf models: $count, IM commands: ${imCmd?.let(::javaName) ?: "not found"}")
    }

    private fun isMessage(cls: String): Boolean {
        var c: String? = cls
        var n = 0
        while (c != null && n++ < 8) {
            if (c == MESSAGE || c == ANDROID_MESSAGE) return true
            c = supers[c]
        }
        return false
    }

    private fun allFields(cls: String): Map<String, Field> {
        val all = HashMap<String, Field>()
        var c: String? = cls
        var n = 0
        while (c != null && n++ < 8) { fields[c]?.forEach { (k, v) -> all.putIfAbsent(k, v) }; c = supers[c] }
        return all
    }

    /**
     * What a field holds, for matching wire types: n number (varint or fixed),
     * f float, d double, s text, b bytes, m message, e enum; a leading r for
     * repeated, "map" for maps. The class of a message or enum comes second.
     */
    private fun kind(f: Field): Pair<String, String?> {
        fun one(t: String): Pair<String, String?> = when {
            t in NUMBERS -> "n" to null
            t == "Ljava/lang/Float;" || t == "F" -> "f" to null
            t == "Ljava/lang/Double;" || t == "D" -> "d" to null
            t == "Ljava/lang/String;" -> "s" to null
            t == BYTE_STRING -> "b" to null
            t in enums -> "e" to t
            isMessage(t) -> "m" to t
            else -> "?" to null
        }
        return when (f.type) {
            "Ljava/util/List;" -> {
                val elem = f.generic?.substringAfter('<', "")?.substringBeforeLast('>')?.takeIf { it.isNotEmpty() }
                val (k, c) = elem?.let(::one) ?: ("?" to null)
                "r$k" to c
            }
            "Ljava/util/Map;" -> "map" to null
            else -> one(f.type)
        }
    }

    private fun signatureOf(annos: Set<com.android.tools.smali.dexlib2.iface.Annotation>): String? =
        annos.firstOrNull { it.type == "Ldalvik/annotation/Signature;" }?.elements?.firstOrNull { it.name == "value" }?.value
            ?.let { v -> (v as? ArrayEncodedValue)?.value?.joinToString("") { (it as? StringEncodedValue)?.value.orEmpty() } }

    private fun javaName(type: String) = type.removePrefix("L").removeSuffix(";").replace('/', '.')

    companion object {
        const val FILE = "assets/riba/protos.json"
        private const val WIRE_FIELD = "Lcom/squareup/wire/WireField;"
        private const val WIRE_ENUM = "Lcom/squareup/wire/WireEnum;"
        private const val PROTO_ADAPTER = "Lcom/squareup/wire/ProtoAdapter;"
        private const val MESSAGE = "Lcom/squareup/wire/Message;"
        private const val ANDROID_MESSAGE = "Lcom/squareup/wire/AndroidMessage;"
        private const val BYTE_STRING = "Lokio/ByteString;"
        private val NUMBERS = setOf("Ljava/lang/Integer;", "Ljava/lang/Long;", "Ljava/lang/Boolean;", "I", "J", "Z")
    }
}
