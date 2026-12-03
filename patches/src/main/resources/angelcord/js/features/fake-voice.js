// Fake deafen and Fake mute: change only what others see of your voice state.
//
// Fake deafen: others see you deafened; you still hear the call. By default the mic is really muted
//   when it starts (option "muteOnDeafen"), and "Mute mic" in the call notification mutes or
//   unmutes the real mic at any time without ending the fake deafen.
// Fake mute: others see you muted while your mic keeps sending. Whether they still hear you
//   depends on Discord's servers and clients honouring the flag; test it before relying on it.
//
// How: Discord's local voice state manager sends your state through didCommit(state). The state
// passed on is a copy with selfDeaf/selfMute set; Discord's own copy stays real. Controls live in
// a notification (native side) while you are in a call.

// Notification buttons arrive as native "voice" events; only the running feature handles them.
let voiceHandler = null;
AC.onNative("voice", action => { if (voiceHandler) voiceHandler(action); });

AC.feature({
    id: "fakeVoice",
    start(ctx) {
        const s = {deaf: false, mute: false, manager: null, real: null, wasMuted: false};
        let media = null, actions = null;

        const micMuted = () => { try { return !!(media && media.isSelfMute()); } catch (_) { return false; } };
        const setMic = muted => {
            try {
                if (actions && micMuted() !== muted) actions.toggleSelfMute({playSoundEffect: false});
            } catch (e) { AC.log.error("fakeVoice mic: " + e); }
        };
        const inCall = () => !!(s.real && s.real.channelId != null);
        const resend = () => { try { if (s.manager && s.real) s.manager.didCommit(s.real); } catch (_) {} };
        const report = () => AC.send("call:" + JSON.stringify({
            inCall: inCall(), deaf: s.deaf, mute: s.mute, mic: micMuted(),
        }));

        function setDeaf(on) {
            if (on === s.deaf || (on && !inCall())) return report();
            s.deaf = on;
            if (on) {
                s.wasMuted = micMuted();
                if (ctx.get("muteOnDeafen", true)) setMic(true);
            } else if (ctx.get("muteOnDeafen", true) && !s.wasMuted) {
                setMic(false);
            }
            resend();
            report();
        }
        function setMute(on) {
            if (on === s.mute || (on && !inCall())) return report();
            s.mute = on;
            resend();
            report();
        }

        ctx.waitForStore("MediaEngineStore", m => { media = m; });
        ctx.waitForProps(["toggleSelfMute", "toggleSelfDeaf"], m => { actions = m; });
        AC.waitFor(m => typeof m === "function" && m.prototype && typeof m.prototype.didCommit === "function" &&
            typeof m.prototype.getNextState === "function", Manager => {
            if (!AC.get("fakeVoice", false)) return;
            ctx.before(Manager.prototype, "getNextState", (args, self) => { s.manager = self; });
            ctx.instead(Manager.prototype, "didCommit", (args, orig, self) => {
                const state = args[0];
                if (!state || typeof state !== "object") return orig(args);
                s.manager = self;
                const was = inCall();
                s.real = state;
                if (state.channelId == null) {
                    // Left the call: everything ends, and the mic goes back to how it was.
                    if (s.deaf && ctx.get("muteOnDeafen", true) && !s.wasMuted) setTimeout(() => setMic(false), 0);
                    s.deaf = false;
                    s.mute = false;
                }
                if (was !== inCall()) report();
                if (!s.deaf && !s.mute) return orig(args);
                const shown = Object.assign({}, state, {selfMute: true}, s.deaf ? {selfDeaf: true} : null);
                return orig([shown].concat(args.slice(1)));
            });
        });

        voiceHandler = action => {
            if (action === "deaf") setDeaf(!s.deaf);
            else if (action === "mute") setMute(!s.mute);
            else if (action === "mic") { setMic(!micMuted()); setTimeout(report, 300); }
        };
        ctx.track(() => {
            voiceHandler = null; s.deaf = false; s.mute = false; resend(); AC.send("call:" + JSON.stringify({inCall: false})); });
    },
});
