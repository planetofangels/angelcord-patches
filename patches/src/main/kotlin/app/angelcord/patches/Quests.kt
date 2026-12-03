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
/** OkHttp's merged interceptor (obfuscated) and the references needed to read a request from it. */
internal class OkHttpInterceptor(
    val method: app.morphe.patcher.util.proxy.mutableTypes.MutableMethod,
    val type: String,
    val selector: FieldReference,
    val request: FieldReference,
    val headersField: String,
    val headerGet: MethodReference,
    val proceed: MethodReference,
)

/**
 * Finds the obfuscated class in which R8 merged Discord's User-Agent interceptor (case 0 of a switch
 * on an int field) with OkHttp's own bridge interceptor (which sets "okhttp/..." agents and runs for
 * every OkHttp request). Everything is read from the method's own instructions.
 */
internal fun BytecodePatchContext.findOkHttpInterceptor(): OkHttpInterceptor {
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
    val (type, name) = found ?: error("OkHttp interceptor not found")
    val method = mutableClassDefBy(type).methods.single { it.name == name && it.parameterTypes.size == 1 && it.hasString { s -> s == "User-Agent" } }
    val chain = method.parameterTypes[0].toString()
    val insns = method.implementation!!.instructions.toList()
    fun refs() = insns.mapNotNull { (it as? ReferenceInstruction)?.reference }
    val selector = refs().filterIsInstance<FieldReference>().first { it.definingClass == type && it.type == "I" }
    val request = refs().filterIsInstance<FieldReference>().first { it.definingClass == chain && it.type.startsWith("L") }
    // headers.get(name): one String in, String out, on the type of one of the request's fields.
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
    return OkHttpInterceptor(method, type, selector, request, "${request.type}->${headers.name}:${headers.type}", headerGet, proceed)
}

internal fun BytecodePatchContext.keepQuestDesktopAgent() {
    val i = findOkHttpInterceptor()
    val method = i.method
    val selector = i.selector
    val request = i.request
    val headerGet = i.headerGet
    val proceed = i.proceed
    val type = i.type
    val name = method.name
    check(method.localRegisters() >= 3) { "interceptor has too few free registers" }
    method.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            iget v0, v0, $selector
            if-nez v0, :ac_original
            move-object/from16 v0, p1
            iget-object v0, v0, $request
            iget-object v1, v0, ${i.headersField}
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
