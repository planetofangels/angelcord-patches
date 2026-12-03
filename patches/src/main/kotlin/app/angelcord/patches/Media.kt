package app.angelcord.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel

private const val MEDIA = "Lapp/angelcord/Media;"
private const val AUDIO_MANAGER = "Landroid/media/AudioManager;"

/** The AudioManager calls that put Bluetooth headphones in hands-free mode, and the replacement for each. */
private val handsFreeCalls = mapOf(
    "setMode" to "setMode(${AUDIO_MANAGER}I)V",
    "startBluetoothSco" to "startBluetoothSco($AUDIO_MANAGER)V",
    "setCommunicationDevice" to "setCommunicationDevice(${AUDIO_MANAGER}Landroid/media/AudioDeviceInfo;)Z",
)

@Suppress("unused")
val mediaPatch = bytecodePatch(
    name = "Media and calls",
    description = "Adds two switches to AngelCord settings: keep Bluetooth headphones in music quality during " +
        "calls, and keep voice messages and videos playing in the background. Both are off until you turn them on.",
) {
    compatibleWith(COMPATIBILITY_DISCORD)
    dependsOn(extensionPatch)

    execute {
        guarded("Bluetooth audio") {
            var total = 0
            for ((name, replacement) in handsFreeCalls) {
                total += redirectCalls(
                    isTarget = { it.definingClass == AUDIO_MANAGER && it.name == name },
                    replacement = "$MEDIA->$replacement",
                    // Discord's own audio code; libraries such as WebRTC keep their behaviour.
                    inClass = { it.type.startsWith("Lcom/discord/") },
                )
            }
            check(total > 0) { "no AudioManager calls found in Discord's code" }
            println("[angelcord] Bluetooth audio: $total calls")
        }

        guarded("background voice messages") {
            val method = mutableClassDefBy("Lcom/discord/chat/presentation/message/view/voicemessages/AudioPlayerModule;")
                .methods.single { it.name == "pauseCurrentPlayer" && it.parameterTypes.map(CharSequence::toString) == listOf("Z") }
            check(method.localRegisters() >= 1) { "pauseCurrentPlayer has no free register" }
            method.addInstructionsWithLabels(
                0,
                """
                    invoke-static/range { p1 .. p1 }, $MEDIA->keepAudio(Z)Z
                    move-result v0
                    if-eqz v0, :ac_original
                    return-void
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
        }

        guarded("background videos") {
            // MediaView pauses its video from a React Native LifecycleEventListener (onHostPause) when
            // Discord goes to the background. The listener class is obfuscated, but it is the type of a
            // MediaView field implementing LifecycleEventListener, and onHostPause keeps its name.
            val mediaView = classDefBy("Lcom/discord/chat/presentation/message/view/MediaView;")
            val listener = mediaView.fields.map { it.type }.distinct().firstOrNull { t ->
                runCatching { classDefBy(t) }.getOrNull()?.interfaces?.contains("Lcom/facebook/react/bridge/LifecycleEventListener;") == true
            } ?: error("MediaView lifecycle listener not found")
            val method = mutableClassDefBy(listener).methods.single { it.name == "onHostPause" && it.parameterTypes.isEmpty() }
            check(method.localRegisters() >= 1) { "onHostPause has no free register" }
            method.addInstructionsWithLabels(
                0,
                """
                    invoke-static {}, $MEDIA->keepVideo()Z
                    move-result v0
                    if-eqz v0, :ac_original
                    return-void
                """,
                ExternalLabel("ac_original", method.getInstruction(0)),
            )
        }

        guarded("passkey message") {
            // Passkeys fail in any re-signed Discord (Google checks Discord's signing certificate). Swap
            // Google's "RP ID cannot be validated" for an explanation; the error itself is unchanged.
            val method = mutableClassDefBy("Lcom/discord/security_key/SecurityKeyManagerModule;").methods.single {
                it.name == "reject" && it.parameterTypes.map(CharSequence::toString) ==
                    listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/Throwable;")
            }
            check(method.localRegisters() >= 2) { "reject has no free registers" }
            check((method.implementation?.registerCount ?: 99) <= 16) { "reject has too many registers" }
            method.addInstructions(
                0,
                """
                    move-object v0, p2
                    if-nez v0, :ac_passkey_check
                    if-eqz p3, :ac_passkey_done
                    invoke-virtual {p3}, Ljava/lang/Throwable;->getMessage()Ljava/lang/String;
                    move-result-object v0
                    if-eqz v0, :ac_passkey_done
                    :ac_passkey_check
                    const-string v1, "RP ID cannot be validated"
                    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
                    move-result v1
                    if-eqz v1, :ac_passkey_done
                    const-string p2, "Passkeys and security keys only work in Discord signed by Discord, so they can't work here. Tap Verify with something else to use an authenticator app, SMS or a backup code."
                    :ac_passkey_done
                    nop
                """,
            )
        }
    }
}
