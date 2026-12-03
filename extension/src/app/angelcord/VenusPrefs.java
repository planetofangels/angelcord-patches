package app.angelcord;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Reads the switches the ported Venus page saves (filesDir/venus-patches.json), so native features
 * whose switch lives on that page (Bluetooth, Keep media playing) follow it. Re-read when the file
 * changes, checked at most once a second.
 */
public final class VenusPrefs {
    private static final String FILE = "venus-patches.json";
    private static final long MAX = 4L * 1024 * 1024;
    private static volatile JSONObject cached = new JSONObject();
    private static volatile long stamp = -1, checkedAt;

    private VenusPrefs() {}

    public static boolean bool(String key, boolean fallback) {
        return current().optBoolean(key, fallback);
    }

    private static JSONObject current() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 1000) return cached;
        checkedAt = now;
        try {
            Context c = AngelCord.context();
            if (c == null) return cached;
            File f = new File(c.getFilesDir(), FILE);
            if (!f.isFile() || f.length() > MAX) return cached = new JSONObject();
            long m = f.lastModified() ^ f.length();
            if (m != stamp) {
                cached = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                stamp = m;
            }
        } catch (Throwable ignored) {
        }
        return cached;
    }
}
