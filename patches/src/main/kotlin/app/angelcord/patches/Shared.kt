package app.angelcord.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val EXT_PACKAGE = "Lapp/angelcord/"
internal const val EXT = "Lapp/angelcord/AngelCord;"
internal const val SETTINGS = "Lapp/angelcord/Settings;"
internal const val PRIVACY = "Lapp/angelcord/Privacy;"
internal const val LOADER = "Lapp/angelcord/Loader;"
internal const val HEALTH = "Lapp/angelcord/Health;"

internal val COMPATIBILITY_DISCORD = Compatibility(
    name = "Discord",
    packageName = "com.discord",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x5865F2,
    targets = listOf(
        AppTarget(version = "356.11 - Stable"),
        // Targets are found by stable names (React Native modules, SDK APIs) and strings, so newer
        // versions may work; the launch check reports anything that didn't match.
        AppTarget(version = null, isExperimental = true),
    ),
)

internal object AppOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/discord/MainApplication;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf(),
)

/** Adds the extension and runs AngelCord.init first thing in MainApplication.onCreate. */
internal val extensionPatch = bytecodePatch {
    compatibleWith(COMPATIBILITY_DISCORD)
    extendWith("extensions/angelcord.mpe")

    execute {
        AppOnCreateFingerprint.method.addInstructions(
            0,
            "invoke-static { p0 }, $EXT->init(Landroid/content/Context;)V",
        )
    }
}

// ---- helpers ----

internal fun BytecodePatchContext.guarded(id: String, block: () -> Unit) {
    val ok = try {
        block()
        true
    } catch (t: Throwable) {
        System.err.println("[angelcord] '$id' could not be applied: ${t.message ?: t}")
        false
    }
    mutableClassDefBy(HEALTH).methods.first { it.name == "registerAll" }.addInstructions(
        0,
        """
            const-string p0, "${if (ok) "ok" else "fail"}:$id"
            invoke-static { p0 }, $HEALTH->record(Ljava/lang/String;)V
        """,
    )
}

internal fun Instruction.stringOrNull(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) {
        ((this as ReferenceInstruction).reference as StringReference).string
    } else {
        null
    }

internal fun Method.hasString(test: (String) -> Boolean): Boolean =
    implementation?.instructions?.any { insn -> insn.stringOrNull()?.let(test) == true } == true

internal fun ClassDef.hasString(test: (String) -> Boolean): Boolean = methods.any { it.hasString(test) }

/** Number of registers taken by the parameters, including `this` for instance methods. */
internal fun Method.parameterRegisters(): Int =
    parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 as Int } + if (accessFlags and 0x8 != 0) 0 else 1

internal fun Method.localRegisters(): Int = (implementation?.registerCount ?: 0) - parameterRegisters()

/**
 * Passes matching string constants through [filter] at runtime: after each `const-string vX, "..."`
 * it adds `invoke-static {vX}, filter; move-result-object vX`. The filter decides live (for example
 * from a setting) what the app gets, so the change can be switched off without re-patching.
 */
internal fun BytecodePatchContext.filterStrings(match: (String) -> Boolean, filter: String): Int {
    val classes = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith(EXT_PACKAGE)) return@classDefForEach
        if (classDef.hasString(match)) classes += classDef
    }
    var count = 0
    for (classDef in classes) {
        for (method in mutableClassDefBy(classDef).methods) {
            val impl = method.implementation ?: continue
            val hits = impl.instructions.withIndex()
                .filter { (_, insn) -> insn.stringOrNull()?.let(match) == true }
                .map { (i, insn) -> i to (insn as com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction).registerA }
                .toList()
            // Insert from the end so earlier indices stay valid.
            for ((index, reg) in hits.reversed()) {
                method.addInstructions(
                    index + 1,
                    """
                        invoke-static/range { v$reg .. v$reg }, $filter
                        move-result-object v$reg
                    """,
                )
                count++
            }
        }
    }
    return count
}

/** Replaces every call matching [isTarget] with a static call taking the same registers. */
internal fun BytecodePatchContext.redirectCalls(
    isTarget: (MethodReference) -> Boolean,
    replacement: String,
    inClass: (ClassDef) -> Boolean = { true },
): Int {
    fun Instruction.targetRef(): MethodReference? =
        ((this as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf(isTarget)

    val classes = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith(EXT_PACKAGE)) return@classDefForEach
        val hit = classDef.methods.any { m -> m.implementation?.instructions?.any { it.targetRef() != null } == true }
        if (hit && inClass(classDef)) classes += classDef
    }
    var count = 0
    for (classDef in classes) {
        for (method in mutableClassDefBy(classDef).methods) {
            val impl = method.implementation ?: continue
            val hits = impl.instructions.withIndex().filter { it.value.targetRef() != null }.toList()
            for ((index, insn) in hits) {
                val call = when (insn) {
                    is RegisterRangeInstruction -> {
                        val first = insn.startRegister
                        "invoke-static/range { v$first .. v${first + insn.registerCount - 1} }, $replacement"
                    }
                    is FiveRegisterInstruction -> {
                        val regs = listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                            .take(insn.registerCount)
                        "invoke-static { ${regs.joinToString { "v$it" }} }, $replacement"
                    }
                    else -> continue
                }
                method.replaceInstruction(index, call)
                count++
            }
        }
    }
    return count
}
