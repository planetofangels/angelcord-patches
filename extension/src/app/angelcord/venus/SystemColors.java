package app.angelcord.venus;

import android.content.Context;
import android.content.res.Resources;
import android.os.Build;

import com.facebook.react.bridge.Promise;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import app.angelcord.AngelCord;

/**
 * Material You colors and custom themes, native side (ported from Venus SystemColors). JavaScript
 * reads the wallpaper palette ("colors"), builds a table from Discord's colors to their Material You
 * (or theme) twins and sends it ("map:"). Every color Discord's native views draw passes through its
 * saturation function, which calls remap() first while a table is active. The table is saved so the
 * next start is colored from the first frame; a change shows fully after Discord reopens.
 */
@SuppressWarnings("unused")
public final class SystemColors {
    private static final String PREFIX = "venus-monet-v1:";
    private static final String SAVED = "venus-monet.txt";
    private static final int MAX_ENTRIES = 1024;
    private static final String PREFS = "venus-patches.json";
    private static final long MAX_PREFS = 4L * 1024 * 1024;
    private static final String[] PALETTES = {"accent1", "accent2", "accent3", "neutral1", "neutral2"};
    private static final int[] SHADES = {0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};

    private static final class Table {
        final int[] keys, values;
        final String source;

        Table(int[] keys, int[] values, String source) {
            this.keys = keys;
            this.values = values;
            this.source = source;
        }
    }

    private static final Table EMPTY = new Table(new int[0], new int[0], "");

    /** Read by the patched saturation function first: one field read while off. */
    public static volatile boolean enabled;
    private static volatile Table table = EMPTY;

    private SystemColors() {}

    public static void init(Context context) {
        try {
            File file = new File(context.getFilesDir(), SAVED);
            if (!file.isFile() || file.length() > MAX_ENTRIES * 12L + 16 || !savedOn(new File(context.getFilesDir(), PREFS))) return;
            Table parsed = parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            if (parsed != null) {
                table = parsed;
                enabled = true;
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean savedOn(File file) throws Exception {
        if (!file.isFile() || file.length() > MAX_PREFS) return false;
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        if (!text.contains("\"materialYou\":") && !text.contains("\"customThemes\":")) return false;
        JSONObject json = new JSONObject(text);
        return json.optBoolean("materialYou", false) || json.optBoolean("customThemes", false);
    }

    /** Discord's color to its twin from the active table (alpha kept), or unchanged. */
    public static int remap(int color) {
        Table current = table;
        if (current.keys.length == 0) return color;
        int at = Arrays.binarySearch(current.keys, color & 0xffffff);
        if (at < 0 || at >= current.values.length) return color;
        return (color & 0xff000000) | current.values[at];
    }

    static boolean dispatch(String request, Promise promise) {
        String body = request.substring(PREFIX.length());
        Context context = AngelCord.context();
        try {
            if (body.equals("colors")) {
                promise.resolve(read(context));
            } else if (body.equals("off")) {
                apply(EMPTY, context);
                promise.resolve("off");
            } else if (body.startsWith("map:")) {
                Table parsed = parse(body.substring(4));
                if (parsed == null) {
                    promise.reject("VENUS_MONET", "Bad color table");
                } else {
                    apply(parsed, context);
                    promise.resolve("on");
                }
            } else {
                promise.reject("VENUS_MONET", "Unknown request");
            }
        } catch (Throwable t) {
            promise.resolve("");
        }
        return true;
    }

    /** The wallpaper palette (Android 12+) as {"accent1":["#rrggbb", ...13], ...}, or "". */
    private static String read(Context context) {
        if (Build.VERSION.SDK_INT < 31 || context == null) return "";
        Resources res = context.getResources();
        StringBuilder out = new StringBuilder(1024).append('{');
        for (int p = 0; p < PALETTES.length; p++) {
            if (p > 0) out.append(',');
            out.append('"').append(PALETTES[p]).append("\":[");
            for (int s = 0; s < SHADES.length; s++) {
                int id = res.getIdentifier("system_" + PALETTES[p] + "_" + SHADES[s], "color", "android");
                if (id == 0) return "";
                int color = res.getColor(id, null) & 0xffffff;
                if (s > 0) out.append(',');
                out.append("\"#").append(Integer.toHexString(color | 0x1000000).substring(1)).append('"');
            }
            out.append(']');
        }
        return out.append('}').toString();
    }

    /** "rrggbbRRGGBB" pairs (Discord color, twin), keys strictly ascending. */
    private static Table parse(String text) {
        int size = text.length() / 12;
        if (size == 0 || size > MAX_ENTRIES || text.length() != size * 12) return null;
        int[] keys = new int[size], values = new int[size];
        for (int i = 0; i < size; i++) {
            int key = Integer.parseInt(text.substring(i * 12, i * 12 + 6), 16);
            int value = Integer.parseInt(text.substring(i * 12 + 6, i * 12 + 12), 16);
            if (i > 0 && key <= keys[i - 1]) return null;
            keys[i] = key;
            values[i] = value;
        }
        return new Table(keys, values, text);
    }

    private static void apply(Table next, Context context) {
        if (next.source.equals(table.source)) return;
        table = next;
        enabled = next.keys.length > 0;
        if (context == null) return;
        try {
            File file = new File(context.getFilesDir(), SAVED);
            if (next.keys.length == 0) {
                file.delete();
            } else {
                File temp = new File(context.getFilesDir(), SAVED + ".tmp");
                Files.write(temp.toPath(), next.source.getBytes(StandardCharsets.UTF_8));
                if (!temp.renameTo(file)) temp.delete();
            }
        } catch (Throwable ignored) {
        }
    }
}
