// Unlock Discord experiments: shows Discord's own Dev Tools and Experiments pages in Settings.
// Based on Experiments by maisy. Only changes what this phone shows; nothing is sent.
//
// Discord shows them to staff. isStaffEnv(user) answers true for you, and the experiment stores
// are re-initialized once with your user carrying the STAFF flag (the same action Discord uses
// for its overlay), after each connection.

const EXPERIMENT_STORES = ["ExperimentStore", "DeveloperExperimentStore"];

AC.feature({
    id: "experiments",
    start(ctx) {
        let users = null, flags = null, dispatcher = null, store = null, done = false;
        const me = () => { try { return users && users.getCurrentUser(); } catch (_) { return null; } };

        ctx.waitForStore("UserStore", s => { users = s; unlock(); });
        ctx.waitForProps(["UserFlags"], m => { flags = m.UserFlags; unlock(); });
        ctx.waitForStore("ExperimentStore", s => { store = s; unlock(); });
        ctx.waitForProps(["isStaffEnv"], m => {
            ctx.after(m, "isStaffEnv", (args, real) => {
                if (real) return;
                const user = args[0], self = me();
                return !!(user && self && user.id === self.id);
            });
        });

        function unlock() {
            const self = me();
            if (done || !dispatcher || !self || !store || !flags || typeof flags.STAFF !== "number") return;
            done = true;
            let handlers;
            try { handlers = dispatcher._actionHandlers.getOrderedActionHandlers({type: "OVERLAY_INITIALIZE"}); }
            catch (_) { return; }
            const action = {
                type: "OVERLAY_INITIALIZE",
                serializedExperimentStore: store.getSerializedState(),
                user: Object.assign({}, self, {flags: (self.flags | 0) | flags.STAFF}),
            };
            (handlers || []).forEach(h => {
                if (h && EXPERIMENT_STORES.includes(h.name) && typeof h.actionHandler === "function") {
                    try { h.actionHandler(action); } catch (_) {}
                }
            });
            try { store.emitChange(); } catch (_) {}
            AC.log.info("experiments unlocked");
        }
        // Each new connection resets the stores, so unlock again.
        const onOpen = () => { done = false; setTimeout(unlock, 0); };
        ctx.waitForProps(["dispatch", "subscribe", "_actionHandlers"], d => {
            dispatcher = d;
            d.subscribe("CONNECTION_OPEN", onOpen);
            ctx.track(() => d.unsubscribe("CONNECTION_OPEN", onOpen));
            unlock();
        });
    },
});
