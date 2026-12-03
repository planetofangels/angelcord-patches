package app.angelcord.venus;

import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.facebook.react.bridge.Promise;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.angelcord.AngelCord;

/**
 * Use your phone's font (ported from Venus SystemFont): Discord's own fonts (gg sans, Noto Sans,
 * Ginto, gg mono) become the phone's sans-serif or monospace font, or an imported font file,
 * keeping each weight and italic. Every Discord text asks ReactFontManager.getTypeface first.
 * Read once at startup so every screen uses one font; changing it restarts Discord.
 */
@SuppressWarnings("unused")
public final class SystemFont {
    private static final String PREFS = "venus-patches.json";
    private static final long MAX_PREFS = 4L * 1024 * 1024;
    private static final String FOLDER = "venus-files", FONT_FILE = "font.ttf", NAME_FILE = "font.name";
    private static final long MAX_FONT = 32L * 1024 * 1024;
    private static final String PREFIX = "venus-font-v1:";

    // First name in a family list such as "ggsans-Bold, NotoSans-Bold". Display-name style fonts never match.
    private static final Pattern DISCORD_FAMILY =
            Pattern.compile("^\\s*(ggsans|gg sans|NotoSans|ABCGinto[A-Za-z]*|ggmono|SourceCodePro)([^,]*)");
    private static final Pattern MONOSPACE = Pattern.compile("^(ggmono|SourceCodePro)$");
    private static final Object SKIP = new Object();
    private static final ConcurrentHashMap<String, Object[]> cache = new ConcurrentHashMap<>();

    /** Read by the patched font lookup first, so it costs one field read while the setting is off. */
    public static volatile boolean enabled;
    /** True when the patched font lookup has anything to do: phone font on, or an imported emoji font. */
    public static volatile boolean hooked;
    private static volatile Typeface imported;
    private static volatile boolean useFile;

    private SystemFont() {}

    /** Reads the saved setting once, before any text is drawn. Any problem leaves Discord's fonts alone. */
    public static void init(Context context) {
        imported = null;
        boolean on;
        try {
            File file = new File(context.getFilesDir(), PREFS);
            on = Build.VERSION.SDK_INT >= 28 && file.isFile() && file.length() <= MAX_PREFS && savedOn(file);
        } catch (Throwable t) {
            on = false;
        }
        if (on && useFile) {
            try {
                imported = load(new File(new File(context.getFilesDir(), FOLDER), FONT_FILE));
            } catch (Throwable t) {
                imported = null;
            }
        }
        enabled = on;
    }

    private static boolean savedOn(File file) throws Exception {
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        if (!text.contains("\"systemFont\":true") && !text.contains("\"systemFont\":\"")) return false;
        JSONObject saved = new JSONObject(text);
        useFile = "file".equals(saved.optString("systemFontSource", "phone"));
        return saved.optBoolean("systemFont", false);
    }

    private static Typeface load(File file) {
        if (!file.isFile() || file.length() < 12 || file.length() > MAX_FONT) return null;
        Typeface made = Typeface.createFromFile(file);
        return made == null || made == Typeface.DEFAULT ? null : made;
    }

    /** TrueType, OpenType, TrueType collection or Apple TrueType. */
    private static boolean looksLikeFont(File file) throws Exception {
        byte[] head = new byte[4];
        try (FileInputStream in = new FileInputStream(file)) {
            if (in.read(head) != 4) return false;
        }
        int tag = ((head[0] & 255) << 24) | ((head[1] & 255) << 16) | ((head[2] & 255) << 8) | (head[3] & 255);
        return tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74746366 || tag == 0x74727565;
    }

    static boolean dispatch(String request, Promise promise) {
        String action = request.substring(PREFIX.length());
        if (action.equals("info")) {
            promise.resolve(info());
        } else if (action.equals("remove")) {
            Context c = AngelCord.context();
            if (c != null) {
                new File(new File(c.getFilesDir(), FOLDER), FONT_FILE).delete();
                new File(new File(c.getFilesDir(), FOLDER), NAME_FILE).delete();
            }
            promise.resolve("removed");
        } else if (action.startsWith("import:")) {
            importFile(action.substring(7), promise);
        } else if (action.equals("restart")) {
            restart(promise);
        } else {
            promise.reject("VENUS_FONT", "Unknown font request");
        }
        return true;
    }

    /** Reopens Discord so a changed font applies everywhere at once. */
    static void restart(Promise promise) {
        Context context = AngelCord.context();
        Intent launch = context == null ? null : context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        ComponentName component = launch == null ? null : launch.getComponent();
        if (component == null) {
            promise.reject("VENUS_FONT", "Discord's start screen is unavailable");
            return;
        }
        promise.resolve("restarting");
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                context.startActivity(Intent.makeRestartActivityTask(component));
            } catch (Throwable ignored) {
            }
            Runtime.getRuntime().exit(0);
        }, 250);
    }

    private static String info() {
        Context context = AngelCord.context();
        if (context == null) return "{}";
        try {
            File folder = new File(context.getFilesDir(), FOLDER);
            File font = new File(folder, FONT_FILE);
            if (!font.isFile()) return "{}";
            File names = new File(folder, NAME_FILE);
            String name = names.isFile() && names.length() < 1024
                    ? new String(Files.readAllBytes(names.toPath()), StandardCharsets.UTF_8) : "";
            return new JSONObject().put("name", name).put("size", font.length()).put("active", imported != null).toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    /** Copies a picked font (a private copy in Discord's cache) into Discord's files after checking it. */
    private static void importFile(String json, Promise promise) {
        Context context = AngelCord.context();
        if (context == null) {
            promise.reject("VENUS_FONT", "unavailable");
            return;
        }
        Thread worker = new Thread(() -> {
            File picked = null;
            try {
                JSONObject request = new JSONObject(json);
                picked = new File(request.optString("path", ""));
                String cacheDir = context.getCacheDir().getCanonicalPath() + File.separator;
                if (!picked.getCanonicalPath().startsWith(cacheDir) || !picked.isFile()) {
                    promise.reject("VENUS_FONT", "unreadable");
                    return;
                }
                if (picked.length() > MAX_FONT) {
                    promise.reject("VENUS_FONT", "too-large");
                    return;
                }
                if (!looksLikeFont(picked) || load(picked) == null) {
                    promise.reject("VENUS_FONT", "not-a-font");
                    return;
                }
                File folder = new File(context.getFilesDir(), FOLDER);
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    promise.reject("VENUS_FONT", "unreadable");
                    return;
                }
                File temporary = new File(folder, FONT_FILE + ".tmp");
                Files.copy(picked.toPath(), temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (!temporary.renameTo(new File(folder, FONT_FILE))) {
                    temporary.delete();
                    promise.reject("VENUS_FONT", "unreadable");
                    return;
                }
                String name = request.optString("name", "");
                if (name.length() > 120) name = name.substring(0, 120);
                Files.write(new File(folder, NAME_FILE).toPath(), name.getBytes(StandardCharsets.UTF_8));
                promise.resolve(info());
            } catch (Throwable t) {
                promise.reject("VENUS_FONT", "unreadable");
            } finally {
                try {
                    if (picked != null) picked.delete();
                } catch (Throwable ignored) {
                }
            }
        }, "AngelCord-Font-Import");
        worker.setDaemon(true);
        worker.start();
    }

    /** Called first by ReactFontManager.getTypeface while on; same nearest-style rule as React Native. */
    public static Typeface typeface(String family, boolean italic, int weight) {
        try {
            // React Native emojis ask for the imported emoji font by this family name.
            if (SystemEmoji.FAMILY.equals(family)) return SystemEmoji.imported;
            return typeface(family, weight < 700 ? (italic ? 2 : 0) : (italic ? 3 : 1));
        } catch (Throwable t) {
            return null;   // Discord loads its own font
        }
    }

    /** The system typeface for one of Discord's families, or null to let Discord load its own. */
    public static Typeface typeface(String family, int nearestStyle) {
        if (!enabled || family == null || nearestStyle < 0 || nearestStyle > 3) return null;
        Object[] slots = cache.get(family);
        if (slots == null) {
            Object[] made = new Object[4];
            Object[] prev = cache.size() < 256 ? cache.putIfAbsent(family, made) : null;
            slots = prev != null ? prev : made;
        }
        Object cached = slots[nearestStyle];
        if (cached != null) return cached == SKIP ? null : (Typeface) cached;
        Typeface made = make(family, nearestStyle);
        slots[nearestStyle] = made != null ? made : SKIP;
        return made;
    }

    private static Typeface make(String family, int nearestStyle) {
        Matcher m = DISCORD_FAMILY.matcher(family);
        if (!m.lookingAt() || Build.VERSION.SDK_INT < 28) return null;
        String suffix = m.group(2) == null ? "" : m.group(2);
        int weight = suffix.contains("ExtraBold") ? 800 : suffix.contains("Black") ? 900
                : suffix.matches(".*Semi[Bb]old.*") ? 600 : suffix.contains("Bold") ? 700 : suffix.contains("Medium") ? 500 : 400;
        // ReactFontManager's nearest style: 1 bold, 2 italic, 3 bold italic.
        if ((nearestStyle & 1) != 0 && weight < 700) weight = 700;
        boolean italic = suffix.contains("Italic") || (nearestStyle & 2) != 0;
        Typeface base = MONOSPACE.matcher(m.group(1)).matches() ? Typeface.MONOSPACE
                : imported != null ? imported : Typeface.SANS_SERIF;
        Typeface made = Typeface.create(base, weight, italic);
        // Discord's chat font loader rejects anything equal to Typeface.DEFAULT; one weight unit more
        // draws the same but is its own typeface.
        if (made == Typeface.DEFAULT) made = Typeface.create(base, weight + 1, italic);
        return made == Typeface.DEFAULT ? null : made;
    }
}
