        // AngelCord: one plain warning, an hours slider (1-500 grey, 500-10,000 red) and a red button
        // that needs two taps. Hours are still limited by the realistic room on your past days.
        const max = Math.max(1, limit);
        const chosen = Math.max(1, Math.min(max, hours));
        const risky = chosen > 500;
        const armed = step === 1;
        const arm = () => {
            if (!armed) { setStep(1); setTimeout(() => setStep(0), 4000); return; }
            setStep(0);
            badgeGrantHours(chosen);
        };
        return el(RN.View, {style:danger.box},
            title(tr("Risky: your account could be suspended or banned")),
            body(tr("Adding hours tells Discord you played games you never played. That breaks Discord's Terms of Service, and added hours can't be removed. Above 500 hours is much more noticeable.")),
            heading(tr("{n} hours", {n:chosen})),
            el(GrantSlider, {key:"slider", value:chosen, max, onChange:v => { setStep(0); setHours(v); }}),
            body(max < BADGE_GRANT_MAX_TOTAL ? tr("Most you can add now: {n} h. It's limited by how much play your account's past days can hold, and grows every day.", {n:max})
                : tr("They're spread over your past days like real play and show on your badge within 72 hours.")),
            button("grant", armed ? tr("Tap again to add {n} hours", {n:chosen}) : tr("Add {n} hours", {n:chosen}), arm, chosen < 1, "destructive"),
            button("cancel", tr("Cancel"), props.onClose, false, "secondary"));
    }
    // 1-500 on the first half of the track, 500-10,000 (logarithmic) on the second.
    const BADGE_GRANT_MAX_TOTAL = 10000;
    function grantValue(t) {
        t = Math.max(0, Math.min(1, t));
        const v = t <= 0.5 ? 1 + t / 0.5 * 499 : 500 * Math.pow(20, (t - 0.5) / 0.5);
        const step = v < 100 ? 1 : v < 1000 ? 10 : 100;
        return Math.max(1, Math.min(BADGE_GRANT_MAX_TOTAL, Math.round(v / step) * step));
    }
    function grantPos(v) { return v <= 500 ? (v - 1) / 499 * 0.5 : 0.5 + 0.5 * Math.log(v / 500) / Math.log(20); }
    function GrantSlider(props) {
        const view = React.useRef(null), box = React.useRef({x:0, w:0}), latest = React.useRef(props);
        latest.current = props;
        const [width, setWidth] = React.useState(0);
        const set = pageX => {
            const b = box.current;
            if (!b.w) return;
            const v = Math.min(latest.current.max, grantValue((pageX - b.x) / b.w));
            if (v !== latest.current.value) { haptic("SELECTION"); latest.current.onChange(v); }
        };
        const pan = React.useMemo(() => RN.PanResponder.create({
            onStartShouldSetPanResponder: () => true, onMoveShouldSetPanResponder: () => true,
            onPanResponderTerminationRequest: () => false,
            onPanResponderGrant: (e, g) => set(g.x0), onPanResponderMove: (e, g) => set(g.moveX)}), []);
        const measure = () => { try { view.current && view.current.measure((x, y, w, h, px) => { box.current = {x:px, w}; setWidth(w); }); } catch (_) {} };
        const pos = grantPos(props.value), red = props.value > 500, cap = grantPos(props.max);
        const marks = [[1, "1"], [500, "500"], [1000, "1k"], [5000, "5k"], [10000, "10k"]];
        return el(RN.View, {style:{gap:6, paddingVertical:6}},
            el(RN.View, Object.assign({ref:view, onLayout:measure, style:{height:32, justifyContent:"center"},
                accessible:true, accessibilityRole:"adjustable", accessibilityLabel:tr("Hours to add"), accessibilityValue:{text:String(props.value)},
                accessibilityActions:[{name:"increment"}, {name:"decrement"}],
                onAccessibilityAction:e => {
                    const t = grantPos(props.value) + (e.nativeEvent.actionName === "increment" ? 0.02 : -0.02);
                    props.onChange(Math.min(props.max, grantValue(t)));
                }}, pan.panHandlers),
                el(RN.View, {style:{flexDirection:"row", height:6, borderRadius:3, overflow:"hidden"}},
                    el(RN.View, {style:{flex:1, backgroundColor:"#80848e"}}),
                    el(RN.View, {style:{flex:1, backgroundColor:"#da373c"}})),
                cap < 1 && width ? el(RN.View, {style:{position:"absolute", left:cap * width, right:0, height:6, borderRadius:3, backgroundColor:"#000000", opacity:0.55}}) : null,
                width ? el(RN.View, {style:{position:"absolute", left:pos * width - 11, width:22, height:22, borderRadius:11,
                    backgroundColor:red ? "#da373c" : "#b5bac1", borderWidth:2, borderColor:"#ffffff"}}) : null),
            width ? el(RN.View, {style:{height:16}}, marks.map(([v, label]) => el(RN.Text, {key:label,
                style:{position:"absolute", left:Math.max(0, Math.min(width - 28, grantPos(v) * width - 14)), width:28, textAlign:"center", fontSize:11,
                color:v > 500 ? "#f23f43" : "#949ba4"}}, label))) : null);
    }
