// Full-quality images: load the original upload instead of Discord's resized copy, and bigger
// avatars and banners. Based on Uncompressed Discord Images (Knewest) and HighResProfileImages
// (Kawtious).

const ATTACHMENT = /^(https:\/\/(?:cdn\.discordapp\.com|media\.discordapp\.net))(\/attachments\/[^?#\s]+)(?:\?([^#\s]*))?$/;
const RESIZE_PARAM = /^(?:width|height|format|quality|animated)=/;
// Larger pictures are left resized: decoding a huge original can run the phone out of memory.
const MAX_SIDE = 4096, MAX_PIXELS = 16000000;
const AVATAR = /^https:\/\/(?:cdn\.discordapp\.com|media\.discordapp\.net)\/(?:avatars|banners|guilds)\//;
const AVATAR_SIZE = /([?&])size=(\d+)/;
const AVATAR_CALLS = ["getUserAvatarURL", "getGuildMemberAvatarURL", "getGuildMemberAvatarURLSimple",
    "getUserAvatarSource", "getGuildMemberAvatarSource", "getUserBannerURL", "getGuildMemberBannerURL"];

function originalUrl(src, width, height, gifs) {
    if (typeof src !== "string" || src.length > 2048) return null;
    const m = ATTACHMENT.exec(src);
    const ext = m && /\.(png|jpe?g|webp|gif)$/i.exec(m[2]);
    if (!ext || (ext[1].toLowerCase() === "gif" && !gifs)) return null;
    const w = Number(width), h = Number(height);
    if (!(w > 0 && h > 0) || w > MAX_SIDE || h > MAX_SIDE || w * h > MAX_PIXELS) return null;
    const kept = m[3] ? m[3].split("&").filter(p => p && !RESIZE_PARAM.test(p)) : [];
    return m[1] + m[2] + (kept.length ? "?" + kept.join("&") : "");
}

function biggerAvatar(url, banner) {
    if (typeof url !== "string" || url.length > 2048 || !AVATAR.test(url)) return url;
    const want = banner ? 1024 : 512;
    return url.replace(AVATAR_SIZE, (all, sep, n) => (Number(n) >= want ? all : sep + "size=" + want));
}

AC.feature({
    id: "fullImages",
    start(ctx) {
        ctx.waitForProps(["getMobileOptimizedSrc"], m => {
            ctx.instead(m, "getMobileOptimizedSrc", (args, orig) =>
                originalUrl(args[0], args[1], args[2], ctx.get("gifs", false)) || orig(args));
        });
        if (!ctx.get("avatars", true)) return;
        ctx.waitForProps(["getUserAvatarURL"], m => {
            for (const name of AVATAR_CALLS) {
                if (typeof m[name] !== "function") continue;
                const banner = name.indexOf("Banner") >= 0;
                ctx.after(m, name, (args, ret) => {
                    if (typeof ret === "string") return biggerAvatar(ret, banner);
                    if (ret && typeof ret === "object" && typeof ret.uri === "string") {
                        const uri = biggerAvatar(ret.uri, banner);
                        return uri === ret.uri ? undefined : Object.assign({}, ret, {uri});
                    }
                });
            }
        });
    },
});
