package app.angelcord.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.rawResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel

private const val FILE_MODULE = "Lcom/discord/file_manager/FileModule;"
private const val FILE_BRIDGE = "Lapp/angelcord/venus/FileBridge;"
private const val SYSTEM_FONT = "Lapp/angelcord/venus/SystemFont;"
private const val SYSTEM_EMOJI = "Lapp/angelcord/venus/SystemEmoji;"
private const val SYSTEM_COLORS = "Lapp/angelcord/venus/SystemColors;"
private const val PROMISE = "Lcom/facebook/react/bridge/Promise;"

/** FileModule methods the ported Venus JavaScript uses as a channel to native code. */
private val bridgeMethods = listOf(
    "fileExists", "getSize", "getVideoDimensions", "readAsset",
    "clearFolder", "removeFile", "moveFile", "getFileHash",
)

/** Copies the settings languages into the APK's assets/venus/i18n. */
private val venusLanguages = rawResourcePatch {
    execute {
        val load = { name: String -> object {}.javaClass.getResourceAsStream("/angelcord/venus-i18n/$name")?.use { it.readBytes() } }
        val index = load("index.txt")?.toString(Charsets.UTF_8) ?: throw PatchException("language list missing")
        val folder = get("assets/venus/i18n", false)
        folder.mkdirs()
        for (code in index.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
            if (!Regex("^[A-Za-z-]{2,10}$").matches(code)) throw PatchException("bad language code $code")
            val bytes = load("$code.json") ?: continue
            java.io.File(folder, "$code.json").writeBytes(bytes)
        }
    }
}

/** Native side of the ported Venus features: the FileModule channel, phone font, languages. */
internal val venusNativePatch = bytecodePatch {
    dependsOn(extensionPatch, venusLanguages)

    execute {
        guarded("feature bridge") {
            val module = mutableClassDefBy(FILE_MODULE)
            var n = 0
            for (name in bridgeMethods) {
                val method = module.methods.singleOrNull { it.name == name && it.returnType == "V" && it.implementation != null }
                    ?: continue
                if (method.localRegisters() < 1) continue
                val last = method.parameterRegisters() - 1
                val signature = "Ljava/lang/Object;" + method.parameterTypes.joinToString("")
                method.addInstructionsWithLabels(
                    0,
                    """
                        invoke-static/range { p0 .. p$last }, $FILE_BRIDGE->$name($signature)Z
                        move-result v0
                        if-eqz v0, :ac_original
                        return-void
                    """,
                    ExternalLabel("ac_original", method.getInstruction(0)),
                )
                n++
            }
            check(n >= 5) { "only $n FileModule methods guarded" }
            println("[angelcord] feature bridge: $n FileModule methods")
        }

        guarded("quest desktop agent") { keepQuestDesktopAgent() }

        guarded("Material You native colors") {
            // Discord's applySaturationFactor(int): the static int->int color function every native
            // view color passes through (obfuscated; it converts with Color.colorToHSV and HSVToColor).
            var found: Pair<String, String>? = null
            classDefForEach { c ->
                if (found != null) return@classDefForEach
                for (m in c.methods) {
                    if (m.returnType != "I" || m.accessFlags and 0x8 == 0 || m.parameterTypes.map(CharSequence::toString) != listOf("I")) continue
                    val calls = m.implementation?.instructions?.mapNotNull {
                        ((it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference
                            as? com.android.tools.smali.dexlib2.iface.reference.MethodReference)?.let { r -> r.definingClass + "->" + r.name }
                    }.orEmpty()
                    if ("Landroid/graphics/Color;->colorToHSV" in calls && "Landroid/graphics/Color;->HSVToColor" in calls &&
                        c.methods.any { o -> o.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;", "I") && o.returnType == "I" }) {
                        found = c.type to m.name
                        return@classDefForEach
                    }
                }
            }
            val (type, name) = found ?: error("saturation function not found")
            val method = mutableClassDefBy(type).methods.single { it.name == name && it.returnType == "I" && it.parameterTypes.size == 1 }
            check(method.localRegisters() >= 1) { "saturation function has no free register" }
            method.addInstructionsWithLabels(
                0,
                """
                    sget-boolean v0, $SYSTEM_COLORS->enabled:Z
                    if-eqz v0, :ac_original
                    invoke-static/range { p0 .. p0 }, $SYSTEM_COLORS->remap(I)I
                    move-result p0
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
            println("[angelcord] native colors: $type->$name")
        }

        guarded("phone emojis") {
            // Discord's native image loader: the static byte[] (String uri, String, boolean, …) that
            // opens "emoji://" pictures from the APK's assets (and "data:" URIs).
            var owner: String? = null
            var methodName: String? = null
            classDefForEach { c ->
                if (owner != null || !c.type.startsWith("Lcom/discord/")) return@classDefForEach
                for (m in c.methods) {
                    if (m.returnType == "[B" && m.accessFlags and 0x8 != 0 && m.parameterTypes.firstOrNull()?.toString() == "Ljava/lang/String;" &&
                        m.hasString { it == "emoji://" } && m.hasString { it == "data:" }) {
                        owner = c.type; methodName = m.name
                        return@classDefForEach
                    }
                }
            }
            val method = mutableClassDefBy(owner ?: error("emoji loader not found")).methods.single {
                it.name == methodName && it.returnType == "[B" && it.hasString { s -> s == "emoji://" }
            }
            check(method.localRegisters() >= 1) { "emoji loader has no free register" }
            method.addInstructionsWithLabels(
                0,
                """
                    sget-boolean v0, $SYSTEM_EMOJI->enabled:Z
                    if-eqz v0, :ac_original
                    move-object/from16 v0, p0
                    invoke-static { v0 }, $SYSTEM_EMOJI->png(Ljava/lang/String;)[B
                    move-result-object v0
                    if-eqz v0, :ac_original
                    return-object v0
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
            println("[angelcord] phone emojis: $owner->$methodName")
        }

        guarded("phone font") {
            // React Native's ReactFontManager (obfuscated in 356): the class whose strings include
            // "_bold_italic"; getTypeface(String family, TypefaceStyle style, AssetManager).
            var owner: String? = null
            classDefForEach { c ->
                if (owner == null && c.hasString { it == "_bold_italic" } && c.methods.any { it.returnType == "Landroid/graphics/Typeface;" }) owner = c.type
            }
            val type = owner ?: error("font manager not found")
            val method = mutableClassDefBy(type).methods.single { m ->
                val p = m.parameterTypes.map(CharSequence::toString)
                m.returnType == "Landroid/graphics/Typeface;" && p.size == 3 && p[0] == "Ljava/lang/String;" &&
                    p[2] == "Landroid/content/res/AssetManager;"
            }
            val style = method.parameterTypes[1].toString()
            val styleFields = classDefBy(style).fields.filter { it.accessFlags and 0x8 == 0 }
            val italic = styleFields.single { it.type == "Z" }
            val weight = styleFields.single { it.type == "I" }
            check(method.localRegisters() >= 3) { "getTypeface has too few free registers" }
            method.addInstructionsWithLabels(
                0,
                """
                    sget-boolean v0, $SYSTEM_FONT->hooked:Z
                    if-eqz v0, :ac_original
                    move-object/from16 v2, p2
                    iget-boolean v0, v2, $style->${italic.name}:Z
                    iget v1, v2, $style->${weight.name}:I
                    move-object/from16 v2, p1
                    invoke-static { v2, v0, v1 }, $SYSTEM_FONT->typeface(Ljava/lang/String;ZI)Landroid/graphics/Typeface;
                    move-result-object v0
                    if-eqz v0, :ac_original
                    return-object v0
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
            println("[angelcord] phone font: $type")
        }
    }
}
