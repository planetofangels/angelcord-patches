// Skip "Are you sure?" for deleting and pinning, and always trust links and files.

AC.feature({
    id: "skipConfirm",
    start(ctx) {
        // Only these exact dialogs in Discord's language are skipped (intl message keys):
        // delete message: AMvpS4 / vXZ+Fo, pin: WG5dyo, unpin: NjEPp7. Leave-server, ban,
        // channel and account dialogs never match.
        const DELETE = ["AMvpS4", "vXZ+Fo"], PIN = ["WG5dyo", "NjEPp7"];
        let locale = null;
        ctx.waitForProps(["intl", "t", "getSystemLocale"], m => { locale = m; });

        function texts(node, out, depth) {
            if (node == null || depth > 5) return out;
            if (typeof node === "string") { out.push(node); return out; }
            if (Array.isArray(node)) { node.forEach(n => texts(n, out, depth + 1)); return out; }
            if (node.props) {
                for (const k of ["title", "body", "children"]) texts(node.props[k], out, depth + 1);
            }
            return out;
        }
        function label(key) {
            try {
                const token = locale.t[key];
                const s = token && locale.intl.string(token);
                return typeof s === "string" && s.length > 3 ? s : null;
            } catch (_) { return null; }
        }
        ctx.waitForProps(["show", "close", "closeAll", "openLazy"], alerts => {
            ctx.instead(alerts, "show", (args, orig) => {
                const popup = args[0];
                if (!locale || !popup || typeof popup.onConfirm !== "function") return orig(args);
                const shown = texts([popup.title, popup.body, popup.children], [], 0);
                const is = keys => keys.some(k => { const l = label(k); return l && shown.includes(l); });
                if ((ctx.get("deletes", true) && is(DELETE)) || (ctx.get("pins", true) && is(PIN))) {
                    return popup.onConfirm();
                }
                return orig(args);
            });
        });
    },
});

AC.feature({
    id: "alwaysTrust",
    start(ctx) {
        ctx.waitForStore("MaskedLinkStore", store => {
            ctx.instead(store, "isTrustedDomain", (args, orig) => (ctx.get("links", true) ? true : orig(args)));
        });
        ctx.waitForProps(["isSuspiciousDownload"], m => {
            ctx.instead(m, "isSuspiciousDownload", (args, orig) => (ctx.get("files", true) ? null : orig(args)));
        });
    },
});
