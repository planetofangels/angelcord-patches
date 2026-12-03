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

    /**
     * Called at the start of every JSBundleLoader.loadScript. Writes a small header (settings and
     * the launch check result) plus the script to a file and evaluates it on the same instance.
     * Any failure is logged and Discord loads normally.
     */
    public static void preload(Object loader, JSBundleLoaderDelegate delegate) {
        if (delegate == null || done.put(delegate, Boolean.TRUE) != null) return;
        try {
            Context context = AngelCord.app;
            if (context == null) return;
            if (script == null) script = readAsset(context);

            JSONObject header = new JSONObject();
            header.put("settings", new JSONObject(Settings.json()));
            header.put("failed", new JSONArray(Health.failed));
            // The packaged bundle (an asset) is the one AngelCord's module table was made for;
            // an over-the-air bundle from a file may have different module IDs.
            String kind = loader == null ? "" : loader.getClass().getName();
            header.put("bundle", kind.contains("AssetLoader") ? "asset" : "file");

            File dir = new File(context.getCacheDir(), "angelcord");
            dir.mkdirs();
            File file = new File(dir, "angelcord.js");
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(("globalThis.__ANGELCORD_NATIVE__=" + header + ";\n").getBytes(StandardCharsets.UTF_8));
                out.write(script);
            }
            delegate.loadScriptFromFile(file.getAbsolutePath(), "angelcord.js", true);
            AngelCord.log("script loaded");
        } catch (Throwable t) {
            AngelCord.log("script not loaded: " + t);
        }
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
