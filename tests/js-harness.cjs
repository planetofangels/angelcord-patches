// Runs angelcord.js in Node against fake Metro modules and checks AngelCord's own JS features.
// Usage: node tests/js-harness.cjs patches/src/main/resources/angelcord/angelcord.js
const fs = require("fs");
let failed = 0;
const check = (name, ok, got) => { console.log((ok ? "ok   " : "FAIL ") + name + (ok ? "" : " (got " + JSON.stringify(got) + ")")); if (!ok) failed++; };

const sent = [];
globalThis.nativeModuleProxy = {TTIManagerModule: {logToDevice: m => sent.push(m)}};
globalThis.__ANGELCORD_NATIVE__ = {bundle: "asset", failed: [], settings: {
    anonFiles: true, "anonFiles.prefix": "a.b/../‮exe", "anonFiles.suffix": "x.exe",
    fakeVoice: true, spoofTimeZone: "Asia/Tokyo", spoofRegion: "ja-JP"}};
const realLog = console.log;
console.log = (...a) => { if (!String(a[0]).startsWith("AngelCord ")) realLog(...a); };
eval(fs.readFileSync(process.argv[2], "utf8"));

// Fake Metro: define, require (cached), fileFinishedImporting for source paths.
const mods = {}, cache = {};
globalThis.__d = (f, id) => { mods[id] = f; };
const req = id => {
    if (cache[id]) return cache[id].exports;
    const module = cache[id] = {exports: {}};
    mods[id](globalThis, req, null, null, module, module.exports, []);
    return module.exports;
};
__d((g, r, a, b, module) => { module.exports = {fileFinishedImporting: () => {}}; }, 2);
req(2);
const define = (id, path, make) => __d((g, r, a, b, module) => { module.exports = make(); if (path) req(2).fileFinishedImporting(path); }, id);

define(10, null, () => ({getUploadPayload: u => ({filename: u.filename}), getAttachmentPayload: u => ({filename: u.filename})}));
const committed = [];
class Manager { getNextState() { return 1; } didCommit(s) { committed.push(s); } }
define(11, null, () => ({default: Manager}));
let muted = false;
define(12, null, () => ({default: {getName: () => "MediaEngineStore", isSelfMute: () => muted, isSelfDeaf: () => false}}));
define(13, null, () => ({toggleSelfMute: () => { muted = !muted; }, toggleSelfDeaf: () => {}}));
const listeners = {};
define(14, null, () => ({DeviceEventEmitter: {addListener: (n, f) => { listeners[n] = f; }}, NativeModules: {}}));
define(15, "../discord_common/js/packages/analytics-utils/getSuperProperties.tsx", () => ({getSuperProperties: () => ({os: "Android", system_locale: "de-DE"})}));
for (const id of [10, 11, 12, 13, 14, 15]) req(id);
const event = (type, data) => listeners.angelcord(JSON.stringify({type, data}));

// Random file names
const upload = {filename: "SPOILER_Bank statement.tar.gz"};
const name = req(10).getUploadPayload(upload).filename;
check("random name keeps spoiler and .tar.gz", /^SPOILER_abexe[A-Za-z0-9]{10}xexe\.tar\.gz$/.test(name), name);
check("upload and attachment names match", req(10).getAttachmentPayload(upload).filename === name, req(10).getAttachmentPayload(upload).filename);

// Fake deafen / fake mute / real mute
const m = new Manager(); m.getNextState(); m.didCommit({channelId: "v", selfMute: false, selfDeaf: false});
event("voice", "deaf");
check("fake deafen shows deafened, mic muted", committed.at(-1).selfDeaf === true && muted === true, [committed.at(-1), muted]);
event("voice", "mic");
check("real mute toggle unmutes mic", muted === false, muted);
event("voice", "deaf"); event("voice", "mute");
m.didCommit({channelId: "v", selfMute: false, selfDeaf: false});
check("fake mute shows muted, mic on", committed.at(-1).selfMute === true && !committed.at(-1).selfDeaf && muted === false, [committed.at(-1), muted]);

// Timezone and region
check("JS timezone offset (Tokyo)", new Date("2026-12-03T12:00:00Z").getTimezoneOffset() === -540, new Date().getTimezoneOffset());
check("Intl timezone", Intl.DateTimeFormat().resolvedOptions().timeZone === "Asia/Tokyo", Intl.DateTimeFormat().resolvedOptions().timeZone);
check("super properties region (by source path)", req(15).getSuperProperties().system_locale === "ja-JP", req(15).getSuperProperties());

// Switching a feature off removes its hooks
event("settings", {fakeVoice: false});
m.didCommit({channelId: "v", selfMute: false, selfDeaf: false});
check("fake voice off passes state through", committed.at(-1).selfMute === false, committed.at(-1));
check("native bridge got ready", sent.includes("angelcord:ready"), sent.slice(0, 3));
check("event channel attached", typeof listeners.angelcord === "function", Object.keys(listeners));

async function checkPhotoPrivacy() {
    const requests = [];
    let response = () => ({changed: true, uri: "file:///cache/private.jpg", size: 900});
    define(16, "../discord_common/js/packages/rtn-codegen/js/NativeFileModule.tsx", () => ({default: {
        getSize() {}, readFile() {}, writeFile() {},
        async removeFile(request) {
            const command = JSON.parse(request.slice("venus-compress-v1:".length));
            requests.push(command);
            return command.action === "stripPhotoLocation" ? JSON.stringify(await response()) : "";
        }
    }}));
    class CloudUpload {
        constructor(type, name) {
            this.item = {file: {uri: "content://photos/original", type, name}};
            this._originalMd5 = "original hash";
        }
        reactNativeCompressAndExtractData() { return this.item.file.uri; }
        upload() { return this.item.file.uri; }
        handleError(error) { this.error = error; }
        handleComplete() {}
        cancel() { this.cancelled = true; }
        isCancelled() { return this.cancelled; }
    }
    define(17, "lib/uploader/CloudUpload.tsx", () => ({CloudUpload}));
    req(16); req(17);

    const photo = new CloudUpload("image/jpeg", "photo.jpg");
    const original = photo.item.file;
    check("JPEG cleanup defaults on before Discord uploads", await photo.upload() === "file:///cache/private.jpg");
    check("JPEG cleanup keeps the name, leaves the original alone and invalidates the old hash",
        photo.item.file.name === "photo.jpg" && original.uri === "content://photos/original" &&
        photo.item.file.size === 900 && photo._originalMd5 === null);
    check("upload retry reuses cleaned bytes", await photo.upload() === "file:///cache/private.jpg" && requests.length === 1);
    photo.handleComplete();

    const queued = new CloudUpload("image/jpeg", "queued.jpg");
    check("queued attachments are cleaned before Discord prepares them",
        await queued.reactNativeCompressAndExtractData() === "file:///cache/private.jpg" &&
        await queued.upload() === "file:///cache/private.jpg" &&
        requests.filter(request => request.action === "stripPhotoLocation").length === 2);
    queued.handleComplete();

    event("settings", {stripPhotoLocation: false});
    check("explicit opt-out uploads the original", await new CloudUpload("image/jpeg", "photo.jpg").upload() === original.uri);
    event("settings", {});
    check("other attachment types pass through", await new CloudUpload("image/png", "photo.png").upload() === original.uri);
    let finish;
    response = () => new Promise(resolve => { finish = resolve; });
    const cancelled = new CloudUpload("image/jpeg", "photo.jpg");
    const pending = cancelled.upload();
    await Promise.resolve();
    cancelled.cancel();
    finish({changed: true, uri: "file:///cache/cancelled.jpg", size: 900});
    check("cancel during cleanup stops the upload", await pending === undefined && !cancelled.error);

    response = () => { throw new Error("Cannot read photo"); };
    const unreadable = new CloudUpload("application/octet-stream", "photo.jpeg");
    check("cleanup failure blocks the original upload", await unreadable.upload() === undefined &&
        unreadable.error?.message === "Cannot read photo");
    check("completed upload releases the private copy", requests.some(request => request.action === "release" &&
        request.id === requests[0].id), requests);
}
checkPhotoPrivacy().catch(error => check("photo cleanup harness", false, String(error))).then(() => {
    realLog(failed ? failed + " failed" : "all passed");
    process.exitCode = failed ? 1 : 0;
});
