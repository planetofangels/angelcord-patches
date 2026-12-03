package app.angelcord.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** User-Agent the ported Quests code sends for Play/Activity heartbeats (Discord for Windows). */
internal const val QUEST_DESKTOP_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) discord/"

/**
 * Discord's User-Agent interceptor replaces every request's User-Agent with the Android one. In 356 it
 * is merged into an obfuscated OkHttp interceptor class (a switch on an int field; case 0 is Discord's,
 * another case is OkHttp's bridge, which also sets "okhttp/..." agents). A request whose agent is
 * already Discord for Windows (a Quest heartbeat) skips it. Everything is read from the method's own
 * instructions, so no obfuscated name is hard-coded.
 */
internal fun BytecodePatchContext.keepQuestDesktopAgent() {
    var found: Pair<String, String>? = null
    classDefForEach { c ->
        if (found != null) return@classDefForEach
        for (m in c.methods) {
            if (m.parameterTypes.size == 1 && m.hasString { it == "User-Agent" } && m.hasString { it.startsWith("okhttp/") }) {
                found = c.type to m.name
                return@classDefForEach
            }
        }
    }
    val (type, name) = found ?: error("User-Agent interceptor not found")
    val method = mutableClassDefBy(type).methods.single { it.name == name && it.parameterTypes.size == 1 && it.hasString { s -> s == "User-Agent" } }
    val chain = method.parameterTypes[0].toString()
    val insns = method.implementation!!.instructions.toList()
    fun refs() = insns.mapNotNull { (it as? ReferenceInstruction)?.reference }
    // The int that selects the case: Discord's agent is case 0.
    val selector = refs().filterIsInstance<FieldReference>().first { it.definingClass == type && it.type == "I" }
    // chain.request (field of the chain class) and request.headers.
    val request = refs().filterIsInstance<FieldReference>().first { it.definingClass == chain && it.type.startsWith("L") }
    // headers.get(name): an invoke taking one String and returning String, on the type of one of the
    // request's fields (the headers object).
    val requestFieldTypes = classDefBy(request.type).fields.map { it.type }.toSet()
    val headerGet = refs().filterIsInstance<MethodReference>().first {
        it.returnType == "Ljava/lang/String;" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;") &&
            it.definingClass in requestFieldTypes
    }
    val headers = classDefBy(request.type).fields.first { it.type == headerGet.definingClass }
    val proceed = refs().filterIsInstance<MethodReference>().first {
        it.definingClass == chain && it.parameterTypes.map(CharSequence::toString) == listOf(request.type) &&
            it.returnType == method.returnType
    }
    check(method.localRegisters() >= 3) { "interceptor has too few free registers" }
    method.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            iget v0, v0, $selector
            if-nez v0, :ac_original
            move-object/from16 v0, p1
            iget-object v0, v0, $request
            iget-object v1, v0, ${request.type}->${headers.name}:${headers.type}
            const-string v2, "User-Agent"
            invoke-virtual { v1, v2 }, $headerGet
            move-result-object v1
            if-eqz v1, :ac_original
            const-string v2, "$QUEST_DESKTOP_AGENT"
            invoke-virtual { v1, v2 }, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
            move-result v1
            if-eqz v1, :ac_original
            move-object/from16 v1, p1
            invoke-virtual { v1, v0 }, $proceed
            move-result-object v0
            return-object v0
        """,
        ExternalLabel("ac_original", method.getInstruction(0)),
    )
    println("[angelcord] quest agent: $type->$name")
}
