// Small sending features: Hide typing, Reply without pinging, Leave group chats silently.

AC.feature({
    id: "hideTyping",
    start(ctx) {
        ctx.waitForProps(["startTyping", "stopTyping"], m => {
            ctx.instead(m, "startTyping", () => undefined);
            ctx.instead(m, "stopTyping", () => undefined);
        });
    },
});

AC.feature({
    id: "replyNoPing",
    start(ctx) {
        // Options: servers (default on), group chats (default on), keep the ping when the message pinged you.
        function wanted(params) {
            const channel = params.channel;
            if (!channel) return false;
            const group = channel.type === 3;
            if (channel.guild_id ? !ctx.get("servers", true) : group && !ctx.get("groups", true)) return false;
            if (ctx.get("keepWhenMentioned", false) && params.message && params.message.mentioned) return false;
            return true;
        }
        ctx.waitForProps(["createPendingReply"], m => {
            for (const name of ["createPendingReply", "createShallowPendingReply"]) {
                if (typeof m[name] !== "function") continue;
                ctx.before(m, name, args => {
                    const p = args[0];
                    if (!p || p.shouldMention === false || !wanted(p)) return;
                    return [Object.assign({}, p, {shouldMention: false})].concat(args.slice(1));
                });
            }
        });
    },
});

AC.feature({
    id: "silentLeave",
    start(ctx) {
        // closePrivateChannel(channelId, unused, silent): the third argument leaves without the system message.
        ctx.waitForProps(["closePrivateChannel"], m => {
            ctx.before(m, "closePrivateChannel", args => {
                const next = args.slice();
                while (next.length < 3) next.push(undefined);
                next[2] = true;
                return next;
            });
        });
    },
});
