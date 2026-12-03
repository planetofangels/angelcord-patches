    // AngelCord: "Privacy, calls and media" as a page like Features. Its switches are AngelCord's own
    // settings (AngelCord.get/set, saved natively), because native patches read them, including in
    // safe mode, where the launcher shortcut's Android screen shows the same settings.
    const ACP = global.AngelCord;
    function useAngelCordSettings() {
        const [, bump] = React.useState(0);
        React.useEffect(() => { let live = true; ACP.onSettings(() => { if (live) bump(n => n + 1); }); return () => { live = false; }; }, []);
    }
    function angelCordRestart() {
        try { if (files) files.fileExists("venus-font-v1:restart"); } catch (_) {}
    }
    function askAngelCordRestart(what) {
        confirmAction("Reopen Discord?", what + " applies fully after Discord reopens.", "Reopen now", angelCordRestart);
    }
    let angelCordLists = null;
    function loadAngelCordLists(done) {
        if (angelCordLists) return done(angelCordLists);
        if (!files) return done({zones:["UTC"], regions:["en-US"]});
        Promise.resolve().then(() => files.fileExists("venus-angelcord-v1:lists")).then(text => {
            try { angelCordLists = JSON.parse(text); } catch (_) { angelCordLists = {zones:["UTC"], regions:["en-US"]}; }
            done(angelCordLists);
        }, () => done({zones:["UTC"], regions:["en-US"]}));
    }
    // A choice from a long list: the current value, and when opened a search box and matching rows.
    function SearchPicker(props) {
        const ui = reviewUI();
        const [open, setOpen] = React.useState(false), [query, setQuery] = React.useState(""), [items, setItems] = React.useState(null);
        React.useEffect(() => { if (open && !items) loadAngelCordLists(lists => setItems(lists[props.list] || [])); }, [open]);
        const value = ACP.get(props.setting, "");
        const Row = ui.TableRow, Group = ui.TableRowGroup || RN.View;
        if (!Row) return null;
        const choose = v => { animateLayout(); ACP.set(props.setting, v); setOpen(false); setQuery(""); askAngelCordRestart(tr(props.title)); };
        const q = query.trim().toLowerCase();
        const shown = (items || []).filter(v => !q || v.toLowerCase().indexOf(q) >= 0).slice(0, 40);
        const input = {placeholder:tr("Search"), value:query, autoCorrect:false, autoCapitalize:"none"};
        return el(Group, {key:props.setting, title:tr(props.title)},
            el(Row, {key:"current", label:value ? value : tr("Off (your phone's)"), subLabel:tr(props.hint), icon:props.icon, arrow:true,
                onPress:() => { animateLayout(); setOpen(!open); }}),
            open ? (ui.TextInput ? el(ui.TextInput, Object.assign({key:"search", onChange:t => setQuery(String(t || ""))}, input)) :
                el(RN.TextInput, Object.assign({key:"search", onChangeText:setQuery, style:{fontSize:16, padding:12, color:"#f2f3f5"}}, input))) : null,
            open && value ? el(Row, {key:"off", label:tr("Off (your phone's)"), onPress:() => choose("")}) : null,
            open ? shown.map(v => el(Row, {key:"v" + v, label:(v === value ? "✓ " : "") + v, onPress:() => choose(v)})) : null,
            open && items && !shown.length ? el(Row, {key:"none", label:tr("No matches")}) : null);
    }
    function AngelCordPrivacyPage() {
        useAngelCordSettings(); useSettings();
        const ui = reviewUI();
        if (!React || !RN) return null;
        const Group = ui.TableRowGroup || RN.View, Switch = ui.TableSwitchRow;
        const sw = (key, setting, label, hint, fallback, icon, onChange) => Switch ? el(Switch, {key, label:tr(label), subLabel:hint && tr(hint), icon,
            value:ACP.get(setting, fallback) === true, onValueChange:value => { animateLayout(); (onChange || (v => ACP.set(setting, v)))(value); }}) : null;
        const text = (key, setting, label, fallback) => ui.TextInput ? el(RN.View, {key, style:{paddingHorizontal:16, paddingVertical:6, gap:4}},
            groupTitle(key + "t", label),
            el(ui.TextInput, {value:String(ACP.get(setting, fallback)), onChange:t => ACP.set(setting, setting.endsWith(".length") ? Math.max(4, Math.min(32, parseInt(t, 10) || 10)) : String(t || "")),
                autoCorrect:false, autoCapitalize:"none", keyboardType:setting.endsWith(".length") ? "number-pad" : "default"})) : null;
        const telemetry = value => {
            if (value) { ACP.set("disableTelemetry", true); askAngelCordRestart(tr("Disable telemetry")); return; }
            confirmAction("Turn telemetry back on?",
                "Discord will again receive usage analytics (what you open and tap), crash reports with device details and logs, " +
                "performance stats, your advertising ID and how you installed the app (AppsFlyer).",
                "Turn on telemetry", () => { ACP.set("disableTelemetry", false); askAngelCordRestart(tr("Disable telemetry")); });
        };
        const fake = ACP.get("fakeVoice", false) === true, anon = ACP.get("anonFiles", false) === true;
        const groups = [
            el(Group, {key:"privacy", title:tr("Privacy")},
                sw("telemetry", "disableTelemetry", "Disable telemetry",
                    "Blocks analytics, crash reports, performance and touch logging, AppsFlyer, the advertising ID and the install referrer.",
                    true, rowIcon(8495, "LockIcon"), telemetry),
                sw("bundle", "pinBundle", "Use Discord's bundle from the APK",
                    "Ignore Discord's over-the-air JavaScript updates and run the one AngelCord was checked against. Recommended.",
                    true, rowIcon(16625, "WrenchIcon"), v => { ACP.set("pinBundle", v); askAngelCordRestart(tr("This")); })),
            el(SearchPicker, {key:"tz", setting:"spoofTimeZone", list:"zones", title:"Timezone Discord sees",
                hint:"What Discord's servers and app see. Your own clock doesn't change.", icon:rowIcon(5150, "ClockIcon")}),
            el(SearchPicker, {key:"region", setting:"spoofRegion", list:"regions", title:"Region Discord sees",
                hint:"The region sent with your requests.", icon:rowIcon(9415, "LanguageIcon")}),
            el(Group, {key:"calls", title:tr("Calls")},
                sw("fake", "fakeVoice", "Fake deafen and fake mute",
                    "Controls appear in a notification during calls. Fake deafen: you look deafened but still hear. Fake mute: you look muted but your mic keeps sending.",
                    false, rowIcon(9074, "HeadphonesSlashIcon")),
                fake ? sw("muteOnDeafen", "fakeVoice.muteOnDeafen", "Mute my mic when fake deafen starts", "You can unmute with Mute mic in the notification.", true) : null),
            el(Group, {key:"files", title:tr("Files")},
                sw("anon", "anonFiles", "Random file names", "Files you send get a random name instead of the one on your phone. The file type stays.",
                    false, rowIcon(6927, "EyeSlashIcon"))),
            anon ? text("prefix", "anonFiles.prefix", "Prefix (before the random part)", "") : null,
            anon ? text("suffix", "anonFiles.suffix", "Suffix (before the file type)", "") : null,
            anon ? text("length", "anonFiles.length", "Random characters (4 to 32)", 10) : null,
            footnote("note", "These settings also open from the AngelCord launcher shortcut (long-press the Discord icon), which works even in safe mode.")];
        return settingsBody(ui, groups);
    }
