package app.angelcord;

import android.util.Base64;

import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.ReadableArray;
import com.facebook.react.bridge.WritableArray;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** Runtime side of "Disable telemetry" and timezone/region spoofing. */
@SuppressWarnings("unused")
public final class Privacy {
    private static final String BLOCKED = "https://blocked.invalid/";

    /** Discord's own analytics and metrics endpoints, plus third-party trackers. */
    private static final Pattern TRACKING = Pattern.compile(
            "^https?://[^/]*discord(app)?\\.com/api/(v\\d+/)?(science|track|metrics(/v\\d+)?)(/|\\?|$)"
                    + "|^https?://[^/]*discord(app)?\\.com/error-reporting-proxy/"
                    + "|^https?://[^/]*(sentry\\.io|appsflyer\\.com|appsflyersdk\\.com|app-measurement\\.com"
                    + "|google-analytics\\.com|firebaselogging-pa\\.googleapis\\.com)(/|:|$)",
            Pattern.CASE_INSENSITIVE);

    private Privacy() {}

    // ---- Disable telemetry ----

    /** Sentry DSN strings pass through here. An empty DSN turns Sentry off. */
    public static String dsn(String dsn) {
        return Settings.telemetryOff() ? "" : dsn;
    }

    /** The Play Store install referrer service action; a made-up action can't be bound. */
    public static String referrerAction(String action) {
        return Settings.telemetryOff() ? "app.angelcord.NO_REFERRER" : action;
    }

    /** User-Agent the ported Quests and badges code uses (Discord for Windows); nothing else sends it. */
    private static final String DESKTOP_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) discord/";
    private static final Pattern SCIENCE = Pattern.compile("^https?://[^/]*discord(app)?\\.com/api/(v\\d+/)?science(/|\\?|$)");

    private static final Pattern REQUEST_URL = Pattern.compile("url=([^,}\\s]+)");

    /**
     * Called by OkHttp's bridge interceptor for every OkHttp request ([request] is OkHttp's obfuscated
     * Request; its toString() is "Request{method=…, url=…, …}"). Throws for tracking endpoints while
     * telemetry is off, except /science with the desktop User-Agent (Complete badges automatically).
     */
    public static void checkOkHttp(Object request, String userAgent) throws java.io.IOException {
        if (request == null || !Settings.telemetryOff()) return;
        String url;
        try {
            java.util.regex.Matcher m = REQUEST_URL.matcher(String.valueOf(request));
            if (!m.find()) return;
            url = m.group(1);
        } catch (Throwable t) {
            return;   // never break a request because the check failed
        }
        if (!TRACKING.matcher(url).find()) return;
        if (SCIENCE.matcher(url).find() && userAgent != null && userAgent.startsWith(DESKTOP_AGENT)) return;
        Health.blocked(url.replaceAll("\\?.*", ""));
        throw new java.io.IOException("Blocked by AngelCord (Disable telemetry)");
    }

    /** Headers of the request whose URL is checked next on this thread (set by the sendRequest patch). */
    private static final ThreadLocal<ReadableArray> pendingHeaders = new ThreadLocal<>();

    public static void requestHeaders(ReadableArray headers) {
        pendingHeaders.set(headers);
    }

    private static boolean desktopAgent(ReadableArray headers) {
        if (headers == null) return false;
        try {
            for (int i = 0; i < headers.size(); i++) {
                ReadableArray pair = headers.getArray(i);
                if ("User-Agent".equalsIgnoreCase(pair.getString(0))) {
                    String v = pair.getString(1);
                    return v != null && v.startsWith(DESKTOP_AGENT);
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * URL of every JavaScript fetch/XHR. Tracking endpoints go to an address that doesn't exist.
     * Exception: "Complete badges automatically" reports play time through /science with the desktop
     * User-Agent; that request passes, so the feature works while telemetry is blocked.
     */
    public static String url(String url) {
        ReadableArray headers = pendingHeaders.get();
        pendingHeaders.remove();
        if (url == null || !Settings.telemetryOff()) return url;
        if (SCIENCE.matcher(url).find() && desktopAgent(headers)) return url;
        if (TRACKING.matcher(url).find()) {
            Health.blocked(url.replaceAll("\\?.*", ""));
            return BLOCKED;
        }
        return url;
    }

    /** Headers of every JavaScript fetch/XHR, as [[name, value], ...]. */
    public static ReadableArray headers(ReadableArray headers) {
        String tz = Settings.timeZone();
        String region = Settings.region();
        if (headers == null || (tz.isEmpty() && region.isEmpty())) return headers;
        try {
            WritableArray out = Arguments.createArray();
            for (int i = 0; i < headers.size(); i++) {
                ReadableArray pair = headers.getArray(i);
                String name = pair.getString(0);
                String value = pair.getString(1);
                String changed = null;
                if (!tz.isEmpty() && "X-Discord-Timezone".equalsIgnoreCase(name)) {
                    changed = tz;
                } else if (!region.isEmpty() && "X-Super-Properties".equalsIgnoreCase(name)) {
                    changed = superProperties(value, region);
                }
                if (changed == null) {
                    out.pushArray(pair);
                } else {
                    WritableArray p = Arguments.createArray();
                    p.pushString(name);
                    p.pushString(changed);
                    out.pushArray(p);
                }
            }
            return out;
        } catch (Throwable t) {
            AngelCord.log("headers: " + t);
            return headers;
        }
    }

    /** X-Super-Properties is base64 JSON describing the client; sets its system_locale. */
    private static String superProperties(String value, String region) {
        try {
            JSONObject o = new JSONObject(new String(Base64.decode(value, Base64.DEFAULT), StandardCharsets.UTF_8));
            if (o.has("system_locale")) o.put("system_locale", region);
            return Base64.encodeToString(o.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        } catch (Throwable t) {
            return value;
        }
    }

    // ---- Timezone and region ----

    /** Replaces TimeZone.getDefault() in Discord's code. */
    public static TimeZone timeZone() {
        String id = Settings.timeZone();
        return id.isEmpty() ? TimeZone.getDefault() : TimeZone.getTimeZone(id);
    }

    /** Replaces Locale.getDefault() in Discord's code. */
    public static Locale locale() {
        String tag = Settings.region();
        return tag.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(tag);
    }
}
