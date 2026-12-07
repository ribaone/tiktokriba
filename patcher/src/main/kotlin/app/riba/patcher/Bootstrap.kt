package app.riba.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool

/**
 * The only changes the patcher makes to TikTok's own code: a few methods get a
 * guard in front of them. Each one is renamed to `<name>$riba` and a short
 * method takes its place that asks TikTok Riba first:
 *
 *   Application.attachBaseContext  Riba.attach(app, base): start the mod; false = TikTok must not run
 *   Application.onCreate           Riba.allowed()
 *   AppComponentFactory.instantiateActivity/Service/Receiver/Provider
 *                                  Riba.stubX(): while TikTok is stopped, a stand-in component
 *                                  (for activities, the kill-switch screen) instead of TikTok's
 *
 * The guards need no hooks, so they hold even when the mod's hooks could not start.
 */
object Bootstrap {
    const val RIBA = "Lapp/riba/Riba;"
    const val SUFFIX = "\$riba"

    private const val CONTEXT = "Landroid/content/Context;"
    private const val LOADER = "Ljava/lang/ClassLoader;"
    private const val STRING = "Ljava/lang/String;"
    private const val INTENT = "Landroid/content/Intent;"

    enum class Kind { ATTACH, ALLOW, STUB }

    class Guard(val name: String, val params: List<String>, val returns: String, val call: ImmutableMethodReference, val kind: Kind)

    private fun riba(name: String, params: List<String>, returns: String) = ImmutableMethodReference(RIBA, name, params, returns)

    val APPLICATION = listOf(
        Guard("attachBaseContext", listOf(CONTEXT), "V", riba("attach", listOf("Landroid/app/Application;", CONTEXT), "Z"), Kind.ATTACH),
        Guard("onCreate", emptyList(), "V", riba("allowed", emptyList(), "Z"), Kind.ALLOW),
    )

    val FACTORY = listOf(
        stub("instantiateActivity", listOf(LOADER, STRING, INTENT), "Landroid/app/Activity;", "stubActivity"),
        stub("instantiateService", listOf(LOADER, STRING, INTENT), "Landroid/app/Service;", "stubService"),
        stub("instantiateReceiver", listOf(LOADER, STRING, INTENT), "Landroid/content/BroadcastReceiver;", "stubReceiver"),
        stub("instantiateProvider", listOf(LOADER, STRING), "Landroid/content/ContentProvider;", "stubProvider"),
    )

    private fun stub(name: String, params: List<String>, returns: String, call: String) =
        Guard(name, params, returns, riba(call, emptyList(), returns), Kind.STUB)

    fun dexVersion(dex: ByteArray): Int = String(dex, 4, 3, Charsets.US_ASCII).toIntOrNull()
        ?: throw PatchException("not a dex file")

    fun defines(dex: ByteArray, type: String): Boolean =
        DexBackedDexFile(Opcodes.forDexVersion(dexVersion(dex)), dex).classes.any { it.type == type }

    /** [dex] with [guards] put in front of [type]'s methods. */
    fun guard(dex: ByteArray, type: String, guards: List<Guard>): ByteArray {
        val opcodes = Opcodes.forDexVersion(dexVersion(dex))
        val file = DexBackedDexFile(opcodes, dex)
        val pool = DexPool(opcodes)
        var found = false
        for (cls in file.classes) {
            if (cls.type == type) {
                found = true
                pool.internClass(withGuards(cls, guards))
            } else {
                pool.internClass(cls)
            }
        }
        if (!found) throw PatchException("$type is not in this dex")
        val store = MemoryDataStore()
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }

    private fun withGuards(cls: ClassDef, guards: List<Guard>): ClassDef {
        val methods = cls.methods.toMutableList<Method>()
        if (methods.any { it.name.endsWith(SUFFIX) }) {
            throw PatchException("this apk already has TikTok Riba in it; start from an official TikTok apk")
        }
        val superclass = cls.superclass ?: throw PatchException("${cls.type} has no superclass")
        for (g in guards) {
            val index = methods.indexOfFirst { it.name == g.name && it.parameterTypes == g.params && it.returnType == g.returns }
            val original: MethodReference
            val invoke: Opcode
            val flags: Int
            if (index >= 0) {
                val m = methods[index]
                if (m.implementation == null) throw PatchException("${cls.type}.${g.name} has no code")
                methods[index] = ImmutableMethod(
                    m.definingClass, m.name + SUFFIX, m.parameters, m.returnType,
                    m.accessFlags, m.annotations, m.hiddenApiRestrictions, m.implementation,
                )
                original = ImmutableMethodReference(cls.type, m.name + SUFFIX, g.params, g.returns)
                invoke = if (AccessFlags.PRIVATE.isSet(m.accessFlags)) Opcode.INVOKE_DIRECT_RANGE else Opcode.INVOKE_VIRTUAL_RANGE
                flags = m.accessFlags
                Say.info("guarded ${cls.type}->${g.name}")
            } else {
                // Not overridden here: the guard falls through to the superclass.
                original = ImmutableMethodReference(superclass, g.name, g.params, g.returns)
                invoke = Opcode.INVOKE_SUPER_RANGE
                flags = AccessFlags.PUBLIC.value
                Say.info("guarded ${cls.type}->${g.name} (added)")
            }
            methods += ImmutableMethod(
                cls.type, g.name, g.params.map { ImmutableMethodParameter(it, null, null) }, g.returns,
                flags, null, null, guardCode(g, original, invoke),
            )
        }
        return ImmutableClassDef(
            cls.type, cls.accessFlags, cls.superclass, cls.interfaces, cls.sourceFile,
            cls.annotations, cls.fields, methods,
        )
    }

    /**
     * v0 is the guard's own register; p0 = this is v1, the parameters follow.
     * Every parameter here is a reference, one register each.
     */
    private fun guardCode(g: Guard, original: MethodReference, invoke: Opcode): MethodImplementation {
        val ins = 1 + g.params.size
        val code = MethodImplementationBuilder(ins + 1)
        val all = BuilderInstruction3rc(invoke, 1, ins, original)
        when (g.kind) {
            Kind.ATTACH -> {
                code.addInstruction(BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 1, 2, g.call))
                code.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT, 0))
                code.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, code.getLabel("end")))
                code.addInstruction(all)
                code.addLabel("end")
                code.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
            }
            Kind.ALLOW -> {
                code.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0, g.call))
                code.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT, 0))
                code.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, code.getLabel("end")))
                code.addInstruction(all)
                code.addLabel("end")
                code.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
            }
            Kind.STUB -> {
                code.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0, g.call))
                code.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0))
                code.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, code.getLabel("original")))
                code.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0))
                code.addLabel("original")
                code.addInstruction(all)
                code.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0))
                code.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0))
            }
        }
        return code.methodImplementation
    }

    /** Fails unless the mod's dex defines every static method the guards call. */
    fun checkLanding(modDexes: List<ByteArray>, guards: List<Guard>) {
        val riba = modDexes.firstNotNullOfOrNull { dex ->
            DexBackedDexFile(Opcodes.forDexVersion(dexVersion(dex)), dex).classes.firstOrNull { it.type == RIBA }
        } ?: throw PatchException("the mod's dex has no $RIBA; was :mod built?")
        for (g in guards) {
            val ok = riba.methods.any {
                it.name == g.call.name && it.parameterTypes == g.call.parameterTypes &&
                    it.returnType == g.call.returnType && AccessFlags.STATIC.isSet(it.accessFlags)
            }
            if (!ok) throw PatchException("the mod has no static $RIBA->${g.call.name} ${g.call.parameterTypes} ${g.call.returnType}")
        }
    }
}
