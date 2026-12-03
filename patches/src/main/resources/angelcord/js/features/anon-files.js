// Random file names: files you send get a random name instead of the one on your phone,
// optionally with your own prefix and suffix. The real file is untouched; only the name in the
// upload request and in the message's attachment list changes, so both match.
//
// Name: [SPOILER_] + prefix + random + suffix + original extension.
// The extension is split off first, and prefix/suffix can't contain dots, slashes, control or
// direction-override characters, so they can never change or fake the file type.

const MULTI_EXT = ["tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz", "tar.lz4"];
// Bidi overrides/isolates, marks and zero-width characters: they could make "abc.exe" look like "exe.cba".
const UNSAFE = /[\u0000-\u001f\u007f-\u009f؜​-‏‪-‮⁦-⁩﻿]/g;

function cleanPart(text) {
    return String(text || "")
        .replace(UNSAFE, "")
        .replace(/[.\/\\<>:"|?*]/g, "")
        .trim()
        .slice(0, 32);
}

function extensionOf(name) {
    const lower = name.toLowerCase();
    for (const ext of MULTI_EXT) {
        if (lower.endsWith("." + ext) && lower.length > ext.length + 1) return ext;
    }
    const dot = lower.lastIndexOf(".");
    if (dot <= 0 || dot === lower.length - 1) return "";
    const ext = lower.slice(dot + 1);
    return /^[a-z0-9]{1,10}$/.test(ext) ? ext : "";
}

function anonName(real, ctx) {
    const spoiler = /^SPOILER_/i.test(real) ? "SPOILER_" : "";
    const ext = extensionOf(real.replace(/^SPOILER_/i, ""));
    const length = Math.max(4, Math.min(32, Number(ctx.get("length", 10)) || 10));
    const stem = cleanPart(ctx.get("prefix", "")) + AC.randomString(length) + cleanPart(ctx.get("suffix", ""));
    return spoiler + stem + (ext ? "." + ext : "");
}

AC.feature({
    id: "anonFiles",
    start(ctx) {
        // One name per upload object, so the upload request and the attachment list agree.
        const names = new WeakMap();
        function nameFor(upload) {
            if (!upload || typeof upload !== "object" || typeof upload.filename !== "string") return null;
            const known = names.get(upload);
            // A converted file (HEIC to JPEG) changes its extension: give it a fresh name.
            if (known && known.from === upload.filename) return known.name;
            const name = anonName(upload.filename, ctx);
            names.set(upload, {from: upload.filename, name});
            return name;
        }
        function rename(args, ret) {
            if (!ret || typeof ret !== "object" || typeof ret.filename !== "string") return;
            const name = nameFor(args[0]);
            return name && name !== ret.filename ? Object.assign({}, ret, {filename: name}) : undefined;
        }
        ctx.waitForProps(["getUploadPayload"], m => ctx.after(m, "getUploadPayload", rename));
        ctx.waitForProps(["getAttachmentPayload"], m => ctx.after(m, "getAttachmentPayload", rename));
    },
});
