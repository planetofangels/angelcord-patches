package app.angelcord;

import android.content.Context;

import com.facebook.react.bridge.JSBundleLoaderDelegate;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Runs AngelCord's JavaScript before Discord's bundle, and receives messages from it. */
@SuppressWarnings("unused")
public final class Loader {
    private static final String ASSET = "angelcord/angelcord.js";
    private static final String MESSAGE_PREFIX = "angelcord:";

    /** Delegates (one per React instance) that already ran the script. */
    private static final Map<JSBundleLoaderDelegate, Boolean> done =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static byte[] script;

    private Loader() {}

    private static final String PACKAGED = "assets://index.android.bundle";
    private static final String STARTS = "angelcord_starts";
    /** Launches in a row that didn't reach "JS ready" before the script is skipped (safe mode). */
    static final int SAFE_MODE_AFTER = 3;

    /** Old entry point, for loaders without a free register: script only, never replaces the bundle. */
    public static void preload(Object loader, JSBundleLoaderDelegate delegate) {
        load(loader, delegate, false);
    }

    /**
     * Called at the start of every JSBundleLoader.loadScript. Runs AngelCord's script first, then
     * returns null so Discord's loader continues, or (when "Use Discord's bundle from the APK" is on
     * and this is an over-the-air bundle) loads the packaged bundle itself and returns its URL.
     */
    public static String load(Object loader, JSBundleLoaderDelegate delegate) {
        return load(loader, delegate, true);
    }

    private static String load(Object loader, JSBundleLoaderDelegate delegate, boolean mayPin) {
        // Only the main bundle's loaders: from the APK (asset) or an over-the-air file. Network and split
        // (segment) loaders are left alone, so a segment is never swapped for the main bundle.
        String kind = loader == null ? "" : loader.getClass().getName();
        boolean asset = kind.contains("createAssetLoader");
        boolean fromFile = kind.contains("createFileLoader");
        if (!asset && !fromFile) return null;
        if (delegate == null || done.put(delegate, Boolean.TRUE) != null) return null;
        Context context = AngelCord.app;
        if (context == null) return null;
        boolean pin = mayPin && fromFile && Settings.bool("pinBundle", true);
        try {
            if (safeMode(context)) {
                AngelCord.log("safe mode: script skipped after " + SAFE_MODE_AFTER + " failed starts");
                SafeMode.notify(context);
            } else {
                if (script == null) script = readAsset(context);
                JSONObject header = new JSONObject();
                header.put("settings", new JSONObject(Settings.json()));
                header.put("failed", new JSONArray(Health.failed));
                // The module table matches the packaged bundle; an over-the-air one may differ.
                header.put("bundle", asset || pin ? "asset" : "file");
                File dir = new File(context.getCacheDir(), "angelcord");
                dir.mkdirs();
                File file = new File(dir, "angelcord.js");
                try (OutputStream out = new FileOutputStream(file)) {
                    out.write(("globalThis.__ANGELCORD_NATIVE__=" + header + ";\n").getBytes(StandardCharsets.UTF_8));
                    out.write(script);
                }
                delegate.loadScriptFromFile(file.getAbsolutePath(), "angelcord.js", true);
                AngelCord.log("script loaded");
            }
        } catch (Throwable t) {
            AngelCord.log("script not loaded: " + t);
        }
        if (!pin) return null;
        try {
            delegate.loadScriptFromAssets(context.getAssets(), PACKAGED, false);
            AngelCord.log("running the packaged bundle instead of an over-the-air one");
            return PACKAGED;
        } catch (Throwable t) {
            AngelCord.log("packaged bundle: " + t);
            return null;
        }
    }

    /** Counts this start; true when the last starts never reached "JS ready". */
    private static boolean safeMode(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("angelcord", Context.MODE_PRIVATE);
        int starts = prefs.getInt(STARTS, 0);
        if (starts >= SAFE_MODE_AFTER) return true;
        prefs.edit().putInt(STARTS, starts + 1).commit();
        return false;
    }

    static boolean inSafeMode(Context context) {
        return context.getSharedPreferences("angelcord", Context.MODE_PRIVATE).getInt(STARTS, 0) >= SAFE_MODE_AFTER;
    }

    /** Leaves safe mode: the next start runs the script again. */
    static void resetStarts(Context context) {
        context.getSharedPreferences("angelcord", Context.MODE_PRIVATE).edit().putInt(STARTS, 0).commit();
    }

    /**
     * Messages from JavaScript, through TTIManagerModule.logToDevice; [module] is that module, whose
     * context lets native code send events back. Returns true if the message was ours.
     */
    public static boolean message(Object module, String message) {
        if (message == null || !message.startsWith(MESSAGE_PREFIX)) return false;
        Bridge.seen(module);
        String body = message.substring(MESSAGE_PREFIX.length());
        try {
            if (body.startsWith("save:")) {
                Settings.save(body.substring(5));
            } else if (body.startsWith("call:")) {
                CallControls.update(body.substring(5));
            } else if (body.equals("ready")) {
                AngelCord.log("JS ready");
                Context c = AngelCord.app;
                if (c != null) resetStarts(c);
            } else if (body.startsWith("log:")) {
                AngelCord.log("js: " + body.substring(4));
            }
        } catch (Throwable t) {
            AngelCord.log("message: " + t);
        }
        return true;
    }

    private static byte[] readAsset(Context context) throws Exception {
        try (InputStream in = context.getAssets().open(ASSET)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
