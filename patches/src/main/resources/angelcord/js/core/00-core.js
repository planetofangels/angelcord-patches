// AngelCord core: logging, settings, the native bridge, a module finder and a method patcher.
// Runs before Discord's bundle, so nothing of Discord exists yet: modules are picked up as Metro
// defines and initializes them. Nothing here uses fixed module IDs.

const NATIVE = globalThis.__ANGELCORD_NATIVE__ || {settings: {}, failed: []};
const AC = globalThis.AngelCord = {};

// ---- log ----
const logBuffer = [];
function logLine(level, msg) {
    const line = "[" + level + "] " + msg;
    logBuffer.push(line);
    if (logBuffer.length > 300) logBuffer.shift();
    try { (level === "E" ? console.error : console.log)("AngelCord " + line); } catch (_) {}
    if (level !== "D") send("log:" + line);
}
AC.log = {
    info: m => logLine("I", m),
    warn: m => logLine("W", m),
    error: m => logLine("E", m),
    debug: m => logLine("D", m),
    lines: () => logBuffer.slice(),
};

// ---- native bridge ----
// JS -> native: TTIManagerModule.logToDevice("angelcord:...") (patched in Loader.kt).
// native -> JS: DeviceEventEmitter event "angelcord" with a JSON string.
const outbox = [];
let nativeModule = null;
function findNativeModule() {
    if (nativeModule) return nativeModule;
    // Registered as "NativeTTIManagerModule" (Discord 356); older builds used "TTIManagerModule".
    for (const name of ["NativeTTIManagerModule", "TTIManagerModule"]) {
        if (nativeModule) break;
        try {
            const proxy = globalThis.__turboModuleProxy;
            if (typeof proxy === "function") nativeModule = proxy(name);
        } catch (_) {}
        try {
            if (!nativeModule && globalThis.nativeModuleProxy) nativeModule = globalThis.nativeModuleProxy[name];
        } catch (_) {}
    }
    if (nativeModule && typeof nativeModule.logToDevice !== "function") nativeModule = null;
    return nativeModule;
}
function send(message) {
    const m = findNativeModule();
    if (!m) {
        if (outbox.length < 200) outbox.push(message);
        return;
    }
    while (outbox.length) { try { m.logToDevice("angelcord:" + outbox.shift()); } catch (_) {} }
    try { m.logToDevice("angelcord:" + message); } catch (_) {}
}
AC.send = send;

const nativeListeners = {};
AC.onNative = (type, fn) => { (nativeListeners[type] = nativeListeners[type] || []).push(fn); };
function onNativeEvent(json) {
    let msg;
    try { msg = typeof json === "string" ? JSON.parse(json) : json; } catch (e) { return; }
    if (!msg || !msg.type) return;
    for (const fn of nativeListeners[msg.type] || []) {
        try { fn(msg.data); } catch (e) { AC.log.error("native event " + msg.type + ": " + (e && e.stack || e)); }
    }
}

// ---- settings ----
const settings = Object.assign({}, NATIVE.settings || {});
const settingListeners = [];
AC.settings = settings;
/** Reads a setting; [fallback] when it was never set. */
AC.get = (key, fallback) => (key in settings ? settings[key] : fallback);
/** Changes a setting and saves all of them on the native side. */
AC.set = (key, value) => {
    settings[key] = value;
    send("save:" + JSON.stringify(settings));
    for (const fn of settingListeners) { try { fn(key); } catch (_) {} }
};
AC.onSettings = fn => settingListeners.push(fn);
AC.onNative("settings", next => {
    for (const k of Object.keys(settings)) if (!(k in next)) delete settings[k];
    Object.assign(settings, next);
    for (const fn of settingListeners) { try { fn(null); } catch (_) {} }
});

// ---- modules ----
// Metro's prelude sets global.__d (define). We take its place, wrap each module factory, and
// see every module's exports the moment it initializes.
const loaded = [];          // exports of initialized modules
const waiters = [];         // {filter, cb, once}
function checkWaiters(exports) {
    for (let i = 0; i < waiters.length; i++) {
        const w = waiters[i];
        const hit = matchExports(exports, w.filter);
        if (hit === undefined) continue;
        if (w.once) { waiters.splice(i, 1); i--; }
        try { w.cb(hit); } catch (e) { AC.log.error("module hook: " + (e && e.stack || e)); }
    }
}
function matchExports(exports, filter) {
    if (exports == null) return undefined;
    try {
        if (filter(exports)) return exports;
        if (exports.default != null && exports.default !== exports && filter(exports.default)) return exports.default;
    } catch (_) {}
    return undefined;
}
// Source paths: Discord's own modules end with fileFinishedImporting("their/source/path.tsx").
// The module running at that moment is the innermost one on this stack.
const moduleStack = [];
const pathById = {};         // Metro ID -> source path, for modules that have run
/** Extra define-time hooks: before(id, factoryArgs) may return new args; after(id, module, path). */
AC.moduleHooks = {before: null, after: null};
AC.pathOfId = id => pathById[id];
/** True when Discord runs the bundle packaged in the APK (not an over-the-air update). */
AC.packagedBundle = NATIVE.bundle === "asset";
const byPathMap = {};        // path -> module object
const pathHooks = {};        // path -> [fn(exports) -> replacement exports or undefined]
function onFileFinished(path) {
    if (typeof path === "string" && moduleStack.length) moduleStack[moduleStack.length - 1].path = path;
}
function onModuleLoaded(module, path) {
    if (path) {
        byPathMap[path] = module;
        const hooks = pathHooks[path];
        if (hooks) {
            for (const fn of hooks) {
                try { const r = fn(module.exports); if (r !== undefined) module.exports = r; }
                catch (e) { AC.log.error("path hook " + path + ": " + (e && e.stack || e)); }
            }
        }
    }
    const exports = module && module.exports;
    if (exports == null || (typeof exports !== "object" && typeof exports !== "function")) return;
    if (!hookedFileFinished && typeof exports.fileFinishedImporting === "function") hookFileFinished(exports);
    loaded.push(exports);
    if (waiters.length) checkWaiters(exports);
}
let hookedFileFinished = false;
function hookFileFinished(exports) {
    const orig = exports.fileFinishedImporting;
    const wrapped = function (path) { onFileFinished(path); return orig.apply(this, arguments); };
    if (setValue(exports, "fileFinishedImporting", wrapped)) hookedFileFinished = true;
}
function wrapDefine(define) {
    return function angelcordDefine(factory, id, deps) {
        if (typeof factory === "function") {
            const original = factory;
            arguments[0] = function (g, req, iDefault, iAll, module) {
                const frame = {path: null};
                let args = arguments;
                if (AC.moduleHooks.before) {
                    try { args = AC.moduleHooks.before(id, Array.prototype.slice.call(arguments)) || arguments; } catch (_) {}
                }
                moduleStack.push(frame);
                let r;
                try { r = original.apply(this, args); }
                finally { moduleStack.pop(); }
                if (frame.path) pathById[id] = frame.path;
                // Hooks that may replace the exports run first, so the finder sees the final ones.
                if (AC.moduleHooks.after) {
                    try { AC.moduleHooks.after(id, module, frame.path); } catch (e) { AC.log.error("module hook: " + e); }
                }
                try { onModuleLoaded(module, frame.path); } catch (_) {}
                return r;
            };
        }
        return define.apply(this, arguments);
    };
}

/** Exports of the module from source file [path] (e.g. "stores/UserStore.tsx"), if loaded. */
AC.findByPath = path => (byPathMap[path] ? byPathMap[path].exports : undefined);
/**
 * Runs [fn(exports)] when the module from [path] finishes loading, before other modules use it;
 * a returned value replaces its exports. If it already loaded, runs now (replacement then only
 * reaches later users).
 */
AC.hookPath = (path, fn) => {
    const m = byPathMap[path];
    if (m) {
        try { const r = fn(m.exports); if (r !== undefined) m.exports = r; }
        catch (e) { AC.log.error("path hook " + path + ": " + e); }
        return;
    }
    (pathHooks[path] = pathHooks[path] || []).push(fn);
};
AC.waitForPath = (path, cb) => AC.hookPath(path, e => { cb(e); });
(function hookMetro() {
    let current;
    try {
        Object.defineProperty(globalThis, "__d", {
            configurable: true,
            get: () => current,
            set: d => { current = typeof d === "function" ? wrapDefine(d) : d; },
        });
    } catch (e) {
        logLine("E", "cannot hook Metro: " + e);
    }
})();

// `in` never runs getters, so checking a module can't make it (or React Native's lazy index) load anything.
const byProps = props => m => props.every(p => p in m);
const byName = name => m => typeof m === "function" && (m.displayName === name || m.name === name);
const byStore = name => m => typeof m.getName === "function" && m.getName() === name;

/** First loaded module matching [filter], or undefined. */
AC.find = filter => {
    for (const exports of loaded) {
        const hit = matchExports(exports, filter);
        if (hit !== undefined) return hit;
    }
    return undefined;
};
AC.findByProps = (...props) => AC.find(byProps(props));
AC.findStore = name => AC.find(byStore(name));
/** Calls [cb] with the first module matching [filter], now or when it loads. */
AC.waitFor = (filter, cb) => {
    const hit = AC.find(filter);
    if (hit !== undefined) { cb(hit); return; }
    waiters.push({filter, cb, once: true});
};
AC.waitForProps = (props, cb) => AC.waitFor(byProps(props), cb);
AC.waitForName = (name, cb) => AC.waitFor(byName(name), cb);
AC.waitForStore = (name, cb) => AC.waitFor(byStore(name), cb);
AC.filters = {byProps, byName, byStore};

// ---- patcher ----
const PATCHES = Symbol("angelcord.patches");
function patchMethod(obj, name, kind, fn) {
    if (!obj) throw new Error("patch " + name + ": no object");
    let orig = obj[name];
    if (typeof orig !== "function") throw new Error("patch " + name + ": not a function");
    let state = orig[PATCHES];
    if (!state) {
        state = {orig, before: [], after: [], instead: []};
        const wrapper = function () {
            let args = Array.prototype.slice.call(arguments);
            for (const b of state.before) {
                try { const r = b(args, this); if (Array.isArray(r)) args = r; } catch (e) { AC.log.error("before " + name + ": " + e); }
            }
            const self = this;
            let call = a => state.orig.apply(self, a);
            for (const i of state.instead) {
                const next = call;
                call = a => { try { return i(a, next, self); } catch (e) { AC.log.error("instead " + name + ": " + e); return next(a); } };
            }
            let ret = call(args);
            for (const a of state.after) {
                try { const r = a(args, ret, this); if (r !== undefined) ret = r; } catch (e) { AC.log.error("after " + name + ": " + e); }
            }
            return ret;
        };
        Object.defineProperty(wrapper, PATCHES, {value: state});
        try { Object.assign(wrapper, orig); } catch (_) {}
        if (!setValue(obj, name, wrapper)) throw new Error("patch " + name + ": read-only");
    }
    state[kind].push(fn);
    return () => {
        const list = state[kind];
        const i = list.indexOf(fn);
        if (i >= 0) list.splice(i, 1);
    };
}
function setValue(obj, name, value) {
    try { obj[name] = value; if (obj[name] === value) return true; } catch (_) {}
    try {
        Object.defineProperty(obj, name, {value, writable: true, configurable: true, enumerable: true});
        return obj[name] === value;
    } catch (_) { return false; }
}
AC.patch = {
    /** fn(args, self) may return a new args array. */
    before: (obj, name, fn) => patchMethod(obj, name, "before", fn),
    /** fn(args, ret, self) may return a replacement result. */
    after: (obj, name, fn) => patchMethod(obj, name, "after", fn),
    /** fn(args, orig, self): call orig(args) to run the original. */
    instead: (obj, name, fn) => patchMethod(obj, name, "instead", fn),
};

// ---- features ----
// A feature is on when settings[id] is true. It starts when switched on and stops when switched off.
const features = [];
AC.feature = def => { features.push(Object.assign({running: false, unpatches: []}, def)); };
function featureCtx(f) {
    return {
        get: (k, d) => AC.get(f.id + "." + k, d),
        set: (k, v) => AC.set(f.id + "." + k, v),
        // Records patches so stopping the feature removes them.
        track: un => { f.unpatches.push(un); return un; },
        // Like AC.waitForProps, but skipped when the feature was switched off before the module loaded.
        waitForProps: (props, cb) => AC.waitForProps(props, m => { if (f.running) cb(m); }),
        waitForStore: (name, cb) => AC.waitForStore(name, m => { if (f.running) cb(m); }),
        // Patches that are removed again when the feature stops.
        before: (o, n, fn) => { f.unpatches.push(AC.patch.before(o, n, fn)); },
        after: (o, n, fn) => { f.unpatches.push(AC.patch.after(o, n, fn)); },
        instead: (o, n, fn) => { f.unpatches.push(AC.patch.instead(o, n, fn)); },
    };
}
function optionsOf(f) {
    const prefix = f.id + ".";
    return JSON.stringify(Object.keys(settings).filter(k => k.startsWith(prefix)).sort().map(k => [k, settings[k]]));
}
function syncFeature(f) {
    const want = AC.get(f.id, false) === true;
    // A changed option restarts a running feature, so options never need an app restart.
    const options = optionsOf(f);
    if (want && f.running && f.options !== undefined && options !== f.options) {
        f.options = options;
        stopFeature(f);
    }
    f.options = options;
    if (want === f.running) return;
    if (want) {
        f.running = true;
        try { f.start(featureCtx(f)); AC.log.info("started " + f.id); }
        catch (e) { AC.log.error("start " + f.id + ": " + (e && e.stack || e)); }
    } else {
        stopFeature(f);
    }
}
function stopFeature(f) {
    f.running = false;
    for (const un of f.unpatches.splice(0)) { try { un(); } catch (_) {} }
    try { if (f.stop) f.stop(); } catch (e) { AC.log.error("stop " + f.id + ": " + e); }
    AC.log.info("stopped " + f.id);
}
AC.onSettings(() => features.forEach(syncFeature));

AC.start = () => {
    features.forEach(syncFeature);
    // react-native's own index exports DeviceEventEmitter; native events arrive there.
    // React Native's index can be seen before its DeviceEventEmitter is set up: retry until it is.
    AC.waitForProps(["DeviceEventEmitter", "NativeModules"], rn => {
        let tries = 0;
        const attach = () => {
            let emitter = null;
            try { emitter = rn.DeviceEventEmitter; } catch (_) {}
            if (emitter && typeof emitter.addListener === "function") {
                try { emitter.addListener("angelcord", onNativeEvent); } catch (e) { AC.log.error("events: " + e); }
                send("ready");
                return;
            }
            if (++tries < 120) setTimeout(attach, 250);
            else { AC.log.error("events: DeviceEventEmitter never appeared"); send("ready"); }
        };
        attach();
    });
    if ((NATIVE.failed || []).length) AC.log.warn("native patches failed: " + NATIVE.failed.join(", "));
    // One status line in logcat (release Discord hides console.log, not console.error).
    setTimeout(() => {
        try {
            const v = globalThis.__venusPatches, st = v && v.status;
            console.error("AngelCord status: " + JSON.stringify({
                bridge: !!findNativeModule(), turbo: typeof globalThis.__turboModuleProxy, proxy: typeof globalThis.nativeModuleProxy,
                paths: Object.keys(byPathMap).length, fileHook: hookedFileFinished, loaded: loaded.length,
                venus: !!v, menu: st && st.menu, storage: st && st.storage, env: st && st.environmentReady,
                venusSeen: AC._venusSeen ? AC._venusSeen() : null,
            }));
        } catch (e) { console.error("AngelCord status failed: " + e); }
    }, 15000);
    AC.log.info("AngelCord running, " + features.length + " features");
};

/** Random letters and digits; crypto-quality when available. */
AC.randomString = (length) => {
    const chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    let out = "";
    while (out.length < length) {
        const bytes = new Uint8Array(length);
        let ok = false;
        try { if (globalThis.crypto && crypto.getRandomValues) { crypto.getRandomValues(bytes); ok = true; } } catch (_) {}
        if (!ok) for (let i = 0; i < length; i++) bytes[i] = Math.floor(Math.random() * 256);
        // 248 = 62 * 4: higher bytes are skipped so every character is equally likely.
        for (let i = 0; i < length && out.length < length; i++) if (bytes[i] < 248) out += chars[bytes[i] % 62];
    }
    return out;
};
