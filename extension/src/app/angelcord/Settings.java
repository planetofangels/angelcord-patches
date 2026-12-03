package app.angelcord;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * AngelCord settings. The JavaScript side owns them: it keeps one JSON object and sends it here
 * whenever it changes (Loader.message). Native code only reads the few keys it needs, cached in
 * fields so the patched hot paths don't touch SharedPreferences.
 */
public final class Settings {
    private static final String PREFS = "angelcord";
    private static final String KEY_JSON = "settings";

    private static SharedPreferences prefs;
    private static volatile String json = "{}";
    private static volatile JSONObject parsed = new JSONObject();

    // Native keys. Defaults apply before load() and when a key is missing.
    private static volatile boolean telemetryOff = true;
    private static volatile String timeZone = "";
    private static volatile String region = "";

    private Settings() {}

    static synchronized void load(Context context) {
        if (prefs != null) return;
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        apply(prefs.getString(KEY_JSON, "{}"));
    }

    /** Replaces all settings with [newJson] and saves them. Called from JavaScript. */
    static synchronized void save(String newJson) {
        apply(newJson);
        if (prefs != null) prefs.edit().putString(KEY_JSON, json).apply();
    }

    private static void apply(String newJson) {
        try {
            JSONObject o = new JSONObject(newJson == null || newJson.isEmpty() ? "{}" : newJson);
            telemetryOff = o.optBoolean("disableTelemetry", true);
            timeZone = o.optString("spoofTimeZone", "");
            region = o.optString("spoofRegion", "");
            json = o.toString();
            parsed = o;
        } catch (Throwable t) {
            AngelCord.log("bad settings JSON, keeping the old ones: " + t);
        }
    }

    static String json() {
        return json;
    }

    /** A switch from the settings JSON; [fallback] when it was never set. */
    public static boolean bool(String key, boolean fallback) {
        return parsed.optBoolean(key, fallback);
    }

    /** True while "Disable telemetry" is on (the default). Called by every telemetry stub. */
    public static boolean telemetryOff() {
        return telemetryOff;
    }

    /** Chosen timezone ID, or "" for the phone's own. */
    static String timeZone() {
        return timeZone;
    }

    /** Chosen region as a language tag such as "en-US", or "" for the phone's own. */
    static String region() {
        return region;
    }
}
