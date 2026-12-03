package app.angelcord.venus;

import com.facebook.react.bridge.Promise;

import app.angelcord.AngelCord;

/**
 * Native side of the ported Venus features. Their JavaScript reaches native code through Discord's
 * FileModule methods with a private "venus-<part>-v1:" prefix in a string argument; the patch adds
 * a guard to each such method that calls the matching method here first. True means the request
 * was handled (the Promise is answered); false lets Discord's own code run.
 */
@SuppressWarnings("unused")
public final class FileBridge {
    private FileBridge() {}

    private static String request(String... args) {
        for (String a : args) if (a != null && a.startsWith("venus-") && a.indexOf("-v1:") > 0) return a;
        return null;
    }

    private static boolean route(String request, Promise promise) {
        if (request == null || promise == null) return false;
        try {
            if (request.startsWith("venus-font-v1:")) return SystemFont.dispatch(request, promise);
            if (request.startsWith("venus-i18n-v1:")) return Languages.dispatch(request, promise);
            if (request.startsWith("venus-emoji-v1:")) return SystemEmoji.dispatch(request, promise);
            if (request.startsWith("venus-monet-v1:")) return SystemColors.dispatch(request, promise);
            if (request.startsWith("venus-compress-v1:")) return Compressor.dispatch(request, promise);
            if (request.equals("venus-angelcord-v1:lists")) {
                // Timezones and regions for the in-Discord Privacy page.
                org.json.JSONObject out = new org.json.JSONObject();
                java.util.List<String> zones = new java.util.ArrayList<>();
                zones.add("UTC");
                for (String id : java.util.TimeZone.getAvailableIDs()) {
                    if (id.contains("/") && !id.startsWith("Etc/") && !id.startsWith("SystemV/")) zones.add(id);
                }
                java.util.TreeSet<String> regions = new java.util.TreeSet<>();
                for (java.util.Locale l : java.util.Locale.getAvailableLocales()) {
                    if (!l.getCountry().isEmpty() && l.getVariant().isEmpty() && l.getScript().isEmpty()) regions.add(l.toLanguageTag());
                }
                out.put("zones", new org.json.JSONArray(zones));
                out.put("regions", new org.json.JSONArray(regions));
                promise.resolve(out.toString());
                return true;
            }
            if (request.equals("venus-angelcord-v1:settings")) {
                // The "Privacy, calls and media" row on the AngelCord page.
                android.content.Context c = AngelCord.context();
                if (c != null) {
                    c.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setClassName(c, "app.angelcord.SettingsActivity")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                promise.resolve(Boolean.TRUE);
                return true;
            }
            // Parts that aren't ported answer at once, so the settings page never waits forever.
            promise.reject("ANGELCORD_UNAVAILABLE", "Not available in AngelCord yet");
            return true;
        } catch (Throwable t) {
            AngelCord.log("bridge " + request.substring(0, Math.min(24, request.length())) + ": " + t);
            try {
                promise.reject("ANGELCORD_ERROR", String.valueOf(t.getMessage()));
            } catch (Throwable ignored) {
            }
            return true;
        }
    }

    // One method per guarded FileModule method, with the same parameters (module first).
    public static boolean fileExists(Object module, String path, Promise p) { return route(request(path), p); }
    public static boolean getSize(Object module, String uri, Promise p) { return route(request(uri), p); }
    public static boolean getVideoDimensions(Object module, String uri, Promise p) { return route(request(uri), p); }
    public static boolean readAsset(Object module, String uri, String encoding, Promise p) { return route(request(uri), p); }
    public static boolean clearFolder(Object module, String dir, String path, Promise p) { return route(request(dir, path), p); }
    public static boolean removeFile(Object module, String dir, String path, Promise p) { return route(request(dir, path), p); }
    public static boolean moveFile(Object module, String dir, String from, String to, Promise p) { return route(request(dir, from, to), p); }
    public static boolean getFileHash(Object module, String uri, String algorithm, double chunk, Promise p) { return route(request(uri, algorithm), p); }
}
