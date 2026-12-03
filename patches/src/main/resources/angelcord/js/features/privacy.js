// JavaScript side of "Timezone and region spoofing" (settings: spoofTimeZone, spoofRegion; set in
// the AngelCord screen). The native side changes Java's defaults and HTTP headers; this changes
// what Discord's JavaScript reads, including the client description sent when connecting.

const TZ = AC.get("spoofTimeZone", "");
const REGION = AC.get("spoofRegion", "");

if (TZ) {
    try {
        const DTF = Intl.DateTimeFormat;
        const valid = (() => { try { new DTF("en-US", {timeZone: TZ}); return true; } catch (_) { return false; } })();
        if (valid) {
            // Formatters without an explicit timeZone use the spoofed one.
            const Patched = function DateTimeFormat(locales, options) {
                const opts = Object.assign({}, options || {});
                if (opts.timeZone === undefined) opts.timeZone = TZ;
                return new DTF(locales, opts);
            };
            Patched.prototype = DTF.prototype;
            Patched.supportedLocalesOf = DTF.supportedLocalesOf;
            Intl.DateTimeFormat = Patched;

            // getTimezoneOffset for the spoofed zone, so "local" times agree with it.
            const parts = new DTF("en-US", {timeZone: TZ, hour12: false, year: "numeric", month: "2-digit",
                day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit"});
            const realOffset = Date.prototype.getTimezoneOffset;
            Date.prototype.getTimezoneOffset = function () {
                const t = this.getTime();
                if (isNaN(t)) return realOffset.call(this);
                const p = {};
                for (const x of parts.formatToParts(this)) p[x.type] = x.value;
                const asUtc = Date.UTC(+p.year, +p.month - 1, +p.day, +p.hour % 24, +p.minute, +p.second);
                return Math.round((Math.floor(t / 1000) * 1000 - asUtc) / 60000);
            };
            AC.log.info("JS timezone: " + TZ);
        }
    } catch (e) {
        AC.log.error("timezone spoof: " + e);
    }
}

if (REGION) {
    // getSuperProperties() describes the client in the gateway IDENTIFY and in X-Super-Properties.
    AC.hookPath("../discord_common/js/packages/analytics-utils/getSuperProperties.tsx", exports => {
        try {
            AC.patch.after(exports, "getSuperProperties", (args, ret) => {
                if (ret && typeof ret === "object" && "system_locale" in ret) {
                    return Object.assign({}, ret, {system_locale: REGION});
                }
            });
        } catch (e) {
            AC.log.error("region spoof: " + e);
        }
    });
}
