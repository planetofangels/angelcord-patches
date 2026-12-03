package app.angelcord.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.rawResourcePatch
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element
import app.morphe.patcher.util.smali.ExternalLabel

private const val BUNDLE_LOADER = "Lcom/facebook/react/bridge/JSBundleLoader;"
private const val DELEGATE = "Lcom/facebook/react/bridge/JSBundleLoaderDelegate;"

/** Path of the AngelCord script inside the APK (Loader.java reads it from here). */
internal const val SCRIPT_ASSET = "assets/angelcord/angelcord.js"

/** Copies the built JavaScript into the APK's assets. */
private val scriptAsset = rawResourcePatch {
    execute {
        val script = object {}.javaClass.getResourceAsStream("/angelcord/angelcord.js")
            ?.use { it.readBytes() }
            ?: throw PatchException("angelcord.js missing from the patch bundle (run build.sh)")
        val file = get(SCRIPT_ASSET, false)
        file.parentFile.mkdirs()
        file.writeBytes(script)
    }
}

/** Declares the settings screen. */
private val settingsManifest = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            val activities = manifest.getElementsByTagName("activity")
            for (i in 0 until activities.length) {
                if ((activities.item(i) as Element).getAttribute("android:name") == SETTINGS_ACTIVITY) return@use
            }
            val activity = manifest.createElement("activity")
            activity.setAttribute("android:name", SETTINGS_ACTIVITY)
            activity.setAttribute("android:exported", "false")
            activity.setAttribute("android:label", "AngelCord")
            activity.setAttribute("android:theme", "@android:style/Theme.DeviceDefault.DayNight")
            activity.setAttribute("android:taskAffinity", "app.angelcord.settings")
            application.appendChild(activity)
        }
    }
}

private const val SETTINGS_ACTIVITY = "app.angelcord.SettingsActivity"

/**
 * Runs AngelCord's JavaScript right before Discord's own bundle, without touching the bundle:
 * every JSBundleLoader (asset bundle, or an over-the-air bundle from a file) first asks
 * Loader.preload to evaluate our script on the same React instance.
 */
@Suppress("unused")
val angelCordPatch = bytecodePatch(
    name = "AngelCord",
    description = "Adds the AngelCord settings page and runs its features. Needed by every feature.",
) {
    compatibleWith(COMPATIBILITY_DISCORD)
    dependsOn(extensionPatch, scriptAsset, settingsManifest, venusNativePatch)

    execute {
        guarded("script loader") {
            val loaders = mutableListOf<String>()
            classDefForEach { if (it.superclass == BUNDLE_LOADER) loaders += it.type }
            check(loaders.isNotEmpty()) { "no JSBundleLoader implementations" }
            var n = 0
            for (type in loaders) {
                val load = mutableClassDefBy(type).methods.singleOrNull {
                    it.name == "loadScript" && it.parameterTypes.map(CharSequence::toString) == listOf(DELEGATE)
                } ?: continue
                if (load.localRegisters() >= 1) {
                    // Loader.load may run the packaged bundle itself and return its URL.
                    load.addInstructionsWithLabels(
                        0,
                        """
                            invoke-static/range { p0 .. p1 }, $LOADER->load(Ljava/lang/Object;$DELEGATE)Ljava/lang/String;
                            move-result-object v0
                            if-eqz v0, :ac_original
                            return-object v0
                        """,
                        ExternalLabel("ac_original", load.getInstruction(0)),
                    )
                } else {
                    load.addInstructions(0, "invoke-static/range { p0 .. p1 }, $LOADER->preload(Ljava/lang/Object;$DELEGATE)V")
                }
                n++
            }
            check(n > 0) { "no loadScript methods" }
            println("[angelcord] loader: $n bundle loaders")
        }

        guarded("settings channel") {
            // JS → native messages (settings changes) go through TTIManagerModule.logToDevice, a
            // void(String) React method that exists on every build and does nothing important.
            val method = mutableClassDefBy("Lcom/discord/tti_manager/TTIManagerModule;").methods.single {
                it.name == "logToDevice" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;")
            }
            check(method.localRegisters() >= 1) { "logToDevice has no free register" }
            method.addInstructionsWithLabels(
                0,
                """
                    invoke-static/range { p0 .. p1 }, $LOADER->message(Ljava/lang/Object;Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :ac_original
                    return-void
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
        }
    }
}
