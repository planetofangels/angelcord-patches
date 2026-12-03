#!/usr/bin/env python3
"""
Builds js/venus.js from vendor/venus-bootstrap.js (the Venus Patches 1.21.1 runtime).

Venus found Discord's modules by numeric Metro IDs pinned to Discord 351.11. Here they are
translated through scripts/venus-map.json ({venusId: [currentId, sourcePath, props]}):

- Hooks run after a module loads and are matched by its source path (fileFinishedImporting),
  so they keep working when Discord renumbers modules. Path-less library modules are matched
  by their export names instead.
- Venus's direct requires (global.__r(id)) and dependency-ID comparisons go through the table.
  The current IDs are trusted only for Discord's packaged bundle (AngelCord.packagedBundle); with
  an over-the-air bundle, lookups fall back to modules already seen by path.

Also: features AngelCord implements itself, and the dropped ones, are compiled out; visible
"Venus" becomes "AngelCord". Run: python3 scripts/port_venus.py (build.sh does).
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "vendor/venus-bootstrap.js"
MAP = ROOT / "scripts/venus-map.json"
OUT = ROOT / "patches/src/main/resources/angelcord/js/venus.js"
I18N_SRC = ROOT / "vendor/venus-i18n"
I18N_OUT = ROOT / "patches/src/main/resources/angelcord/venus-i18n"

# Venus feature flags (compiled in). False: dropped, not yet ported natively, or replaced by an
# AngelCord feature (noted).
FEATURES = {
    "picker": True, "copyBios": True, "favouriteAnything": True, "freeNitro": True,
    "noDelete": True, "jumpToTop": True, "hiddenChannels": True, "platformIndicators": True,
    "reviewDB": True, "readAll": True, "quests": True, "gestures": True, "validUser": True,
    "youBarSettings": True, "splitMessages": True, "translate": True, "userNotif": True,
    "accountSwitcher": True, "appIcons": True, "nitroThemes": True, "customThemes": True,
    "iconPacks": True, "serverInfo": True, "serverEdit": True, "fixEmbeds": True, "tenorGifs": True,
    "hideBlocked": True, "cleanChannels": True, "voiceOptions": True,
    "staffTag": True, "removedAlerts": True, "hideAnything": True, "clickableMentions": True,
    "expandBar": True, "guildLurk": True, "timeoutDuration": True, "dndBanners": True,
    "landscapeFull": True, "voiceDownload": True, "cloneExpressions": True, "listenAlong": True,
    "hypeSquad": True, "customIdle": True, "mutualGroupDMs": True, "fastDeleteChannels": True,
    "pauseInvites": True, "viewRaw": False,
    # Native parts ported or re-targeted in Java (app.angelcord.venus, Media.java, Pip.java).
    "systemFont": True, "compressUploads": True, "systemEmoji": True, "materialYou": True,
    "backgroundMedia": True, "noHandsfree": True,
    # Venus's versions of features AngelCord once had twice.
    "noTyping": True, "quietReplies": True, "silentLeave": True, "quickDelete": True, "noConfirmPin": True,
    "alwaysTrust": True, "fullImages": True, "experiments": True,
    # Risky: asks before turning on (Venus's RISKY_FEATURES warning).
    "badges": True,
    # Dropped on request.
    "pastelize": False, "platformSpoof": False, "silentEdit": False, "silentDelete": False,
    "localEdit": False, "messageHighlight": False, "voice": False, "bulkDelete": False,
    # AngelCord's own versions (Privacy, calls and media screen): prefix/suffix, fake mute.
    "anonFiles": False, "fakeDeafen": False,
}

BRIDGE = r'''
    // ---- AngelCord: module access by source path (replaces Venus's pinned-ID define hook) ----
    const AC_ = global.AngelCord;
    const VMAP = __VENUS_MAP__;
    const VBY_PATH = {}, VBY_ID = {}, VPROPS = [];
    for (const vid in VMAP) {
        const [cur, path, props] = VMAP[vid];
        if (path) VBY_PATH[path] = +vid;
        if (cur != null) VBY_ID[cur] = +vid;
        if (!path && props && props.length) VPROPS.push([+vid, props]);
    }
    const vSeen = {};          // venusId -> module (activated or matched)
    let vPropsPath = false;    // the module being matched has a source path: only explicit checks apply
    function V356(vid) { const e = VMAP[vid]; return e && e[0] != null ? e[0] : -1; }
    // Path-less modules whose old export list changed: explicit checks (\`in\` never runs getters).
    const VCUSTOM = {
        120: () => false,
        17: e => "DeviceEventEmitter" in e && "AppRegistry" in e && "NativeModules" in e,
        19: e => typeof e.createElement === "function" && typeof e.useState === "function" && typeof e.useEffect === "function",
        584: e => { const d = e.default; return !!d && typeof d === "object" && typeof d.dispatch === "function" &&
            typeof d.subscribe === "function" && "_actionHandlers" in d; },
        414: e => typeof e === "function" && (e.displayName || e.name) === "Pressable",
        6727: e => "LegacyScrollView" in e && "LegacyTextInput" in e,
        7165: e => "Clipboard" in e && (typeof e.Clipboard === "object" || typeof e.Clipboard === "function"),
    };
    function vPropsMatch(exports) {
        if (!exports || (typeof exports !== "object" && typeof exports !== "function")) return null;
        for (const vid in VCUSTOM) {
            if (vSeen[vid]) continue;
            try { if (VCUSTOM[vid](exports)) return +vid; } catch (_) {}
        }
        if (vPropsPath) return null;
        for (let i = 0; i < VPROPS.length; i++) {
            if (VCUSTOM[VPROPS[i][0]]) continue;
            const [vid, props] = VPROPS[i];
            if (vSeen[vid]) continue;
            let ok = true;
            try { for (let j = 0; j < props.length && ok; j++) ok = props[j] in exports; } catch (_) { ok = false; }
            if (ok) return vid;
        }
        return null;
    }
    // Exports Discord moved to another module in 356 (found by scripts/check_exports.py). Only these
    // are searched: a general search hits Discord's translation table, which answers every name.
    const VMOVED_KEYS = {AuthStates: true, Permissions: true};
    const vMoved = {};
    function venusExportOf(exports, key) {
        const value = exports && exports[key];
        if (value != null || !VMOVED_KEYS[key]) return value;
        if (key in vMoved) return vMoved[key];
        const owner = AC_.find(m => {
            let keys;
            try { keys = Object.keys(m); } catch (_) { return false; }
            return keys.length < 2000 && keys.indexOf(key) >= 0 && m[key] != null && typeof m[key] === "object";
        });
        if (owner === undefined) return value;   // not loaded yet: ask again later
        return (vMoved[key] = owner[key]);
    }
    // Venus's require: the module a Venus ID meant, or null when it can't be identified safely.
    function venusRequire(vid) {
        if (vSeen[vid]) return vSeen[vid].exports;
        const e = VMAP[vid];
        if (!e) return null;
        if (e[1]) { const hit = AC_.findByPath(e[1]); if (hit !== undefined) return hit; }
        if (VCUSTOM[vid]) { const hit = AC_.find(m => { try { return VCUSTOM[vid](m); } catch (_) { return false; } }); if (hit !== undefined) return hit; }
        // global["__r"]: written so the global.__r( rewrite below can't turn it into a call to itself.
        const metroRequire = global["__r"];
        if (e[0] == null || !AC_.packagedBundle || typeof metroRequire !== "function") {
            if (e[2] && e[2].length) return AC_.find(m => e[2].every(p => p in m)) || null;
            return null;
        }
        const exports = metroRequire(e[0]);
        const path = AC_.pathOfId(e[0]);
        if (e[1] && path && path !== e[1]) return null;
        return exports;
    }
    // The Venus ID for a module that is about to run (only from the packaged bundle's table).
    function venusIdBefore(id) { return AC_.packagedBundle ? VBY_ID[id] : undefined; }
    AC_.moduleHooks.before = function (id, args) {
        const vid = venusIdBefore(id);
        if (vid === undefined || targetModules[vid] !== 1) return undefined;
        if (features.hiddenChannels && (vid === 7517 || vid === 6291 || vid === 6362 || vid === 14975 || vid === 14788 || vid === 17190 || vid === 8727) ||
            features.serverEdit && (vid === 8910 || vid === 8911 || vid === 18678)) {
            args[1] = listImport(args[1], vid); args[2] = listImport(args[2], vid); args[3] = listImport(args[3], vid);
            return args;
        }
        if (features.splitMessages && (vid === 9995 || vid === 13811)) {
            args[1] = splitRealImport(args[1]); args[2] = splitRealImport(args[2]); args[3] = splitRealImport(args[3]);
            return args;
        }
        return undefined;
    };
    AC_.moduleHooks.after = function (id, module, path) {
        if (!module || !module.exports) return;
        // Discord's own modules (they have a source path) only load once React Native is set up:
        // the first one is the environment-ready signal (the old ID 120 check matched RN's flag list).
        if (path && !environmentReady) {
            environmentReady = true;
            for (const [pendingId, pending] of deferred) activateModule(pendingId, pending);
            deferred.clear();
        }
        let vid = path ? VBY_PATH[path] : undefined;
        if (vid === undefined) { vPropsPath = !!path; const p = vPropsMatch(module.exports); if (p != null) vid = p; }
        if (vid === undefined || vSeen[vid]) return;
        vSeen[vid] = module;
        if (targetModules[vid] !== 1) return;
        // Before anything reads them: DraftStore keeps its length cap from the moment it loads.
        if (features.splitMessages && vid === 1087) { try { lengthConstants(module.exports); } catch (_) {} }
        if (features.accountSwitcher && vid === 13075) { try { multiAccountConstants(module.exports); } catch (_) {} }
        if (vid === 120) {
            const initialize = module.exports.default;
            let initializing = false;
            if (typeof initialize === "function") module.exports.default = function () {
                if (initializing) return initialize.apply(this, arguments);
                initializing = true;
                let value;
                try { value = initialize.apply(this, arguments); }
                finally { initializing = false; }
                environmentReady = true;
                for (const [pendingId, pending] of deferred) activateModule(pendingId, pending);
                deferred.clear();
                return value;
            };
        } else if (!environmentReady) deferred.set(vid, module);
        else activateModule(vid, module);
    };
'''


def main():
    src = SRC.read_text(encoding="utf-8")
    vmap = json.loads(MAP.read_text(encoding="utf-8"))
    version = re.search(r"^version\s*=\s*(\S+)$",
                        (ROOT / "gradle.properties").read_text(encoding="utf-8"), re.MULTILINE)
    if not version:
        sys.exit("port_venus: version is missing from gradle.properties")

    def sub(old, new, count=1):
        nonlocal src
        n = src.count(old)
        if n != count:
            sys.exit(f"port_venus: expected {count}x {old[:60]!r}, found {n}")
        src = src.replace(old, new)

    sub("const features = /*__FEATURES__*/;", "const features = " + json.dumps(FEATURES, separators=(",", ":")) + ";")
    sub('const REPO = "https://github.com/VenusIsJaded/Venus-Patches";',
        'const REPO = "https://github.com/planetofangels/angelcord-patches";')
    sub('const revision = "1.21.1";', "const revision = " + json.dumps(version[1]) + ";")

    # Debug recording is opt-in. Honor existing settings and backups without Venus's forced opt-in.
    sub("debugLog: true, crashScreen: true,", "debugLog: false, crashScreen: true,", count=2)
    sub("        extra.debugLogDefaultOn = true;\n", "")
    sub("""        // Debug logging became on by default: a settings file from before turns it on once. Turning it off saves
        // debugLogDefaultOn with the file, so it stays off after that.
        if (raw && typeof raw === "object" && raw.debugLogDefaultOn !== true) raw.debugLog = true;
""", "")

    # Prefer the KK preview services. Preserve existing explicit service choices.
    instagram = '["kkinstagram", "KKInstagram", {"instagram.com":"kkinstagram.com"}]'
    sub(instagram + ', ["vxinstagram"', '["vxinstagram"')
    sub('[["oginstagram", "OGInstagram"', '[' + instagram + ', ["oginstagram", "OGInstagram"')

    # Leave TikTok short links alone. KK's regular video URLs work on the bare host.
    sub('["tiktok.com", "vm.tiktok.com", "vt.tiktok.com"]', '["tiktok.com"]')
    sub(r'{"tiktok.com":/^\/(?:@[\w.-]+\/(?:video|photo)\/\d+|t\/\w+)/, "vm.tiktok.com":/^\/\w+/, "vt.tiktok.com":/^\/\w+/}',
        r'/^\/@[\w.-]+\/(?:video|photo)\/\d+/')
    sub('[["fxtiktok", "fxTikTok", {"tiktok.com":"tnktok.com", "vm.tiktok.com":"vm.tnktok.com", "vt.tiktok.com":"vt.tnktok.com"}',
        '[["kktiktok", "KKTikTok", {"tiktok.com":"kktiktok.com"}], ["fxtiktok", "fxTikTok", {"tiktok.com":"tnktok.com"}')
    sub('{"tiktok.com":"tiktxk.com", "vm.tiktok.com":"vm.tiktxk.com", "vt.tiktok.com":"vt.tiktxk.com"}',
        '{"tiktok.com":"tiktxk.com"}')

    sub("    function instrumentCompressUpload(CloudUpload) {",
        (ROOT / "scripts/photo_privacy.js").read_text(encoding="utf-8") +
        "    function instrumentCompressUpload(CloudUpload) {")
    sub("        prototype.reactNativeCompressAndExtractData = function () { return compressUpload(orig, this, arguments); };",
        """        instrumentPrivatePhotoUpload(prototype);
        prototype.reactNativeCompressAndExtractData = function () {
            const preparing = preparePrivatePhoto(this);
            return preparing ? preparing.then(() => compressUpload(orig, this, arguments)) :
                compressUpload(orig, this, arguments);
        };""")
    sub("            prototype[key] = function () { releaseCompress(this, cancelInflight); return method.apply(this, arguments); };",
        """            prototype[key] = function () {
                releaseCompress(this, cancelInflight);
                if (key !== "handleError") releasePrivatePhoto(this, cancelInflight);
                return method.apply(this, arguments);
            };""")

    # Replace Venus's own define hook (decorateDefine ... holdDefine) with the path bridge.
    start = src.index("    function decorateDefine(define) {")
    end_marker = "    else holdDefine(existing);\n"
    end = src.index(end_marker) + len(end_marker)
    src = src[:start] + BRIDGE.replace("__VENUS_MAP__", json.dumps(vmap, separators=(",", ":"))) + src[end:]

    # Quests are risky: switching Quests, Play Quests or Activity Quests on asks first (Venus's
    # risky-feature dialog), and every switch row goes through that check.
    sub("    const RISKY_FEATURES = {badges:", "    const RISKY_FEATURES = {" +
        "quests:() => tr(\"Completing Quests automatically breaks Discord's Terms of Service. Discord may pause Quests on your account, take back rewards, or suspend the account.\"), " +
        "questsPlay:() => tr(\"Play Quests tell Discord you're running the game on the Discord desktop app for Windows. This impersonates another client and is the most likely to get your account flagged or banned.\"), " +
        "questsActivity:() => tr(\"Activity Quests tell Discord you're in an Activity from the desktop app for Windows. This impersonates another client and could get your account flagged or banned.\"), " +
        "badges:")
    sub("            onValueChange:value => { animateLayout(); setSetting(key,value); }}) : null;",
        "            onValueChange:value => { animateLayout(); turnOnAsking(key,value); }}) : null;")
    sub("quests:false, questsVideo:true, questsPlay:true, questsActivity:true,", "quests:false, questsVideo:true, questsPlay:false, questsActivity:false,")
    sub("quests: false, questsVideo: true, questsPlay: true, questsActivity: true,", "quests: false, questsVideo: true, questsPlay: false, questsActivity: false,")

    # Phone emojis: an emoji colour choice on the emoji page (stored as systemEmojiColor). Single-colour
    # emoji fonts are drawn in it, in chat (native) and in React Native lists; colour emoji fonts ignore it.
    sub("systemEmoji:false, systemEmojiSource:\"phone\",", "systemEmoji:false, systemEmojiSource:\"phone\", systemEmojiColor:\"default\",")
    sub("systemEmoji: false, systemEmojiSource: \"phone\",", "systemEmoji: false, systemEmojiSource: \"phone\", systemEmojiColor: \"default\",")
    sub("            (key === \"systemFontSource\" || key === \"systemEmojiSource\") && !FONT_SOURCES.includes(value) ||",
        "            (key === \"systemFontSource\" || key === \"systemEmojiSource\") && !FONT_SOURCES.includes(value) ||\n" +
        "            key === \"systemEmojiColor\" && !(value === \"default\" || /^#[0-9a-fA-F]{6}$/.test(value)) ||")
    sub("""            footnote("note", font ? "Code blocks keep a monospace font.""",
        """            font ? null : radioGroup(ui, "color", "Emoji colour", "systemEmojiColor", on, EMOJI_COLORS.map(([value, label]) =>
                [value, label, value === "default" ? "Emojis keep the font's own colours." : value, rowIcon(13827, "ChatSmileIcon")])),
            footnote("note", font ? "Code blocks keep a monospace font.""")
    sub("    function SystemFontSettings() { return fontFilePage(\"font\"); }",
        "    // Tints single-colour emoji fonts; colour emoji fonts keep their own colours.\n" +
        "    const EMOJI_COLORS = [[\"default\", \"Font's own colours\"], [\"#FFFFFF\", \"White\"], [\"#000000\", \"Black\"], " +
        "[\"#ED4245\", \"Red\"], [\"#FEE75C\", \"Yellow\"], [\"#57F287\", \"Green\"], [\"#5865F2\", \"Blurple\"], " +
        "[\"#EB459E\", \"Pink\"], [\"#9B59B6\", \"Purple\"], [\"#FFA500\", \"Orange\"]];\n" +
        "    function SystemFontSettings() { return fontFilePage(\"font\"); }")
    sub("""        if (emojiSourceInUse === "file") return Object.assign({}, props, {forceTextEmoji:true,
            textEmojiStyle:[props.textEmojiStyle, {fontFamily:"VenusEmoji"}]});
        return Object.assign({}, props, {forceTextEmoji:true});""",
        """        const tint = settings.systemEmojiColor && settings.systemEmojiColor !== "default" ? {color:settings.systemEmojiColor} : null;
        if (emojiSourceInUse === "file") return Object.assign({}, props, {forceTextEmoji:true,
            textEmojiStyle:[props.textEmojiStyle, {fontFamily:"VenusEmoji"}, tint]});
        return Object.assign({}, props, {forceTextEmoji:true, textEmojiStyle:tint ? [props.textEmojiStyle, tint] : props.textEmojiStyle});""")
    # The emoji colour applies at the next start, like the source: changing it offers to reopen.
    sub("        if (key === \"systemEmoji\" && features.systemEmoji && !backup.restoring",
        "        if (key === \"systemEmojiColor\" && settings.systemEmoji && !backup.restoring && status.storage !== \"loading\") later(() => askRestart(\"emoji\"), 0);\n" +
        "        if (key === \"systemEmoji\" && features.systemEmoji && !backup.restoring")

    # Badges "Add hours now": up to 10,000 hours, chosen on a slider (1-500 grey, 500-10,000 red), with one
    # warning and a red button tapped twice instead of checkboxes, a typed word and a dialog.
    start = src.index("        if (step === 0) return el(RN.View, {style:danger.box},")
    end = src.index("    function BadgeSettings() {")
    src = src[:start] + (ROOT / "scripts/badge_panel.js").read_text(encoding="utf-8") + src[end:]
    sub("        return Math.max(0, Math.min(BADGE_GRANT_MAX, room.free, room.total - have, BADGE_TIME_TOP - have, BADGE_TIME_TOP - badgeGrantRecord().hours));",
        "        return Math.max(0, Math.min(BADGE_GRANT_MAX_TOTAL, room.free, room.total - have, BADGE_GRANT_MAX_TOTAL - have, BADGE_GRANT_MAX_TOTAL - badgeGrantRecord().hours));")
    sub("    function badgeGrantTopReached() { const have = badgeGrantHave(); return have != null && have >= BADGE_TIME_TOP || badgeGrantRecord().hours >= BADGE_TIME_TOP; }",
        "    function badgeGrantTopReached() { const have = badgeGrantHave(); return have != null && have >= BADGE_GRANT_MAX_TOTAL || badgeGrantRecord().hours >= BADGE_GRANT_MAX_TOTAL; }")
    sub("tr(\"You're at the 5,000 hour top tier already.\")", "tr(\"You're at the 10,000 hour limit already.\")")
    sub("tr(\"This is the risky way, so it asks you to confirm three times.\")", "tr(\"Risky. Up to 10,000 hours; above 500 is much more noticeable.\")")

    # Exports Discord moved to another module (Constants' AuthStates/Permissions in 356): when a Venus
    # lookup misses, the loaded module that exports that name is used instead.
    sub("            const exports = global.__r(id), value = exports && exports[key];",
        "            const exports = global.__r(id), value = venusExportOf(exports, key);")

    # One place for settings: a "Privacy, calls and media" row in the AngelCord section of Discord's
    # settings opens AngelCord's native screen (telemetry, timezone/region, fake deafen/mute, Bluetooth,
    # background media, random file names) through the FileModule channel.
    sub("        status.menu = true;\n        return next;",
        "        route(\"VENUS_NATIVE\", \"Privacy, calls and media\", [], undefined, venusIcon(8495, \"LockIcon\", icon));\n" +
        "        next.VENUS_NATIVE.screen.getComponent = () => AngelCordPrivacyPage;\n" +
        "        next.VENUS_NATIVE.useDescription = () => tr(\"Telemetry, timezone and region, fake deafen and mute, random file names.\");\n" +
        "        status.menu = true;\n        return next;")
    # The page itself (scripts/privacy_page.js), placed before the settings registry that routes to it.
    sub("    function nativeRegistry(registry) {",
        (ROOT / "scripts/privacy_page.js").read_text(encoding="utf-8") + "    function nativeRegistry(registry) {")
    sub("section(\"Venus\", [\"VENUS_PLUGINS\", \"VENUS_LANGUAGE\", \"VENUS_BACKUP\", \"VENUS_GENERAL\"])",
        "section(\"Venus\", [\"VENUS_PLUGINS\", \"VENUS_NATIVE\", \"VENUS_LANGUAGE\", \"VENUS_BACKUP\", \"VENUS_GENERAL\"])")

    # No "Edit list" button on the Features page (hiding features from the list); the summary stays.
    sub("            el(Press, {onPress:() => setFeatureEdit(!edit), accessibilityRole:\"button\"",
        "            false && el(Press, {onPress:() => setFeatureEdit(!edit), accessibilityRole:\"button\"")

    # Direct requires by Venus ID.
    src = src.replace("global.__r(", "venusRequire(")
    src = src.replace('typeof global.__r !== "function"', "false")
    src = src.replace('typeof global.__r==="function" && ', "")
    src = src.replace('typeof global.__r === "function"', "true")
    src = src.replace("global.__r && venusRequire(", "venusRequire(")
    # Dependency-ID comparisons inside require wrappers (listImport, splitRealImport, ...).
    src = re.sub(r"arguments\[0\] (===|!==) (\d+)", lambda m: f"arguments[0] {m.group(1)} V356({m.group(2)})", src)

    # Visible name. The GitHub owner in links keeps its real name.
    src = src.replace("VenusIsJaded", "\u0000OWNER\u0000").replace("Venus", "AngelCord").replace("\u0000OWNER\u0000", "VenusIsJaded")

    # Language files: English text is the key, so keys get the same rename as the code.
    I18N_OUT.mkdir(parents=True, exist_ok=True)
    for f in sorted(I18N_SRC.iterdir()):
        text = f.read_text(encoding="utf-8")
        text = text.replace("VenusIsJaded", "\u0000OWNER\u0000").replace("Venus", "AngelCord").replace("\u0000OWNER\u0000", "VenusIsJaded")
        (I18N_OUT / f.name).write_text(text, encoding="utf-8")

    header = "/* Ported from Venus Patches 1.21.1 (GPL-3.0) by scripts/port_venus.py. Do not edit; edit the script. */\n"
    OUT.write_text(header + src, encoding="utf-8")
    print(f"port_venus: wrote {OUT.relative_to(ROOT)} ({len(src) // 1024} KiB)")


if __name__ == "__main__":
    main()
