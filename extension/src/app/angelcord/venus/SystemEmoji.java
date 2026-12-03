package app.angelcord.venus;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import com.facebook.react.bridge.Promise;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;

import app.angelcord.AngelCord;

/**
 * Use your phone's emojis (ported from Venus SystemEmoji, re-targeted for Discord 356): Discord's
 * native views load emoji pictures as "emoji://<codepoints>" through one loader
 * (com.discord.nativeapp.modules.*.p); while on, the picture comes from the phone's emoji font, or an
 * imported one, drawn here. An optional colour tints single-colour emoji fonts. React Native emojis
 * are switched to text in JavaScript and ask for the imported font as the "AngelCordEmoji" family.
 */
@SuppressWarnings("unused")
public final class SystemEmoji {
    private static final String PREFS = "venus-patches.json";
    private static final long MAX_PREFS = 4L * 1024 * 1024;
    private static final int SIZE = 128;
    private static final String PREFIX = "venus-emoji-v1:";
    private static final String FOLDER = "venus-emoji-v1";
    private static final String FILES = "venus-files", FONT_FILE = "emoji.ttf", NAME_FILE = "emoji.name";
    private static final long MAX_FONT = 64L * 1024 * 1024;
    /** The family name the ported JavaScript asks React Native for. */
    static final String FAMILY = "AngelCordEmoji";
    private static final String[] EMOJI_FONTS = {"/system/fonts/NotoColorEmoji.ttf",
            "/system/fonts/NotoColorEmojiFlags.ttf", "/system/fonts/SamsungColorEmoji.ttf", "/data/fonts/files"};

    /** Read by the patched loader first, so it costs one field read while off. */
    public static volatile boolean enabled;
    public static volatile Typeface imported;
    private static volatile boolean useFile;
    private static volatile int color;          // 0 = the font's own colours
    private static volatile File directory;
    private static final ConcurrentHashMap<String, byte[]> pngs = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Boolean> unsupported = new ConcurrentHashMap<>();

    private SystemEmoji() {}

    public static void init(Context context) {
        imported = null;
        boolean on = false;
        try {
            File file = new File(context.getFilesDir(), PREFS);
            on = file.isFile() && file.length() <= MAX_PREFS && savedOn(file);
            if (on && useFile) {
                try {
                    imported = load(new File(new File(context.getFilesDir(), FILES), FONT_FILE));
                } catch (Throwable t) {
                    imported = null;
                }
            }
            if (on) {
                // One folder per emoji font + colour, so drawings from another font are never shown.
                File root = new File(context.getCacheDir(), FOLDER);
                File folder = new File(root, fontStamp(context));
                if (folder.isDirectory() || folder.mkdirs()) {
                    directory = folder;
                    Thread cleanup = new Thread(() -> {
                        File[] old = root.listFiles();
                        if (old != null) for (File stale : old) if (!stale.getName().equals(folder.getName())) removeFolder(stale);
                    }, "AngelCord-Emoji-Cleanup");
                    cleanup.setDaemon(true);
                    cleanup.setPriority(Thread.MIN_PRIORITY);
                    cleanup.start();
                } else {
                    on = false;
                }
            }
        } catch (Throwable t) {
            on = false;
        }
        enabled = on;
    }

    private static boolean savedOn(File file) throws Exception {
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        if (!text.contains("\"systemEmoji\":true")) return false;
        JSONObject saved = new JSONObject(text);
        useFile = "file".equals(saved.optString("systemEmojiSource", "phone"));
        String c = saved.optString("systemEmojiColor", "default");
        color = c.matches("#[0-9a-fA-F]{6}") ? Color.parseColor(c) : 0;
        return saved.optBoolean("systemEmoji", false);
    }

    private static String fontStamp(Context context) {
        long stamp = android.os.Build.FINGERPRINT.hashCode() * 31L + color;
        if (imported != null) {
            File f = new File(new File(context.getFilesDir(), FILES), FONT_FILE);
            stamp = stamp * 31 + 7 + f.length() * 13 + f.lastModified();
        }
        for (String path : EMOJI_FONTS) {
            File f = new File(path);
            if (f.exists()) stamp = stamp * 31 + (f.isFile() ? f.length() * 17 : 0L) + f.lastModified();
        }
        return "f" + Long.toHexString(stamp);
    }

    private static void removeFolder(File folder) {
        File[] files = folder.listFiles();
        if (files != null) for (File f : files) f.delete();
        folder.delete();
    }

    private static Typeface load(File file) {
        if (!file.isFile() || file.length() < 12 || file.length() > MAX_FONT) return null;
        Typeface made = Typeface.createFromFile(file);
        return made == null || made == Typeface.DEFAULT ? null : made;
    }

    private static boolean looksLikeFont(File file) throws Exception {
        byte[] head = new byte[4];
        try (FileInputStream in = new FileInputStream(file)) {
            if (in.read(head) != 4) return false;
        }
        int tag = ((head[0] & 255) << 24) | ((head[1] & 255) << 16) | ((head[2] & 255) << 8) | (head[3] & 255);
        return tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74746366 || tag == 0x74727565;
    }

    /** Whether the font draws emojis itself (Android falls back to the phone's font for missing glyphs). */
    private static boolean drawsEmojis(Typeface typeface) {
        for (String sample : new String[]{"😀", "❤️", "👍"}) {
            Bitmap mine = sample(sample, typeface), phone = sample(sample, Typeface.DEFAULT);
            try {
                if (!mine.sameAs(phone)) return true;
            } finally {
                mine.recycle();
                phone.recycle();
            }
        }
        return false;
    }

    private static Bitmap sample(String text, Typeface typeface) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(typeface);
        paint.setTextSize(40f);
        Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        new Canvas(bitmap).drawText(text, 4f, 40f, paint);
        return bitmap;
    }

    static boolean dispatch(String request, Promise promise) {
        String action = request.substring(PREFIX.length());
        if (action.equals("info")) {
            promise.resolve(info());
        } else if (action.equals("remove")) {
            Context c = AngelCord.context();
            if (c != null) {
                new File(new File(c.getFilesDir(), FILES), FONT_FILE).delete();
                new File(new File(c.getFilesDir(), FILES), NAME_FILE).delete();
            }
            promise.resolve("removed");
        } else if (action.startsWith("import:")) {
            importFile(action.substring(7), promise);
        } else if (action.equals("restart")) {
            SystemFont.restart(promise);
        } else {
            promise.reject("VENUS_EMOJI", "Unknown emoji request");
        }
        return true;
    }

    private static String info() {
        Context context = AngelCord.context();
        if (context == null) return "{}";
        try {
            File folder = new File(context.getFilesDir(), FILES);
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

    private static void importFile(String json, Promise promise) {
        Context context = AngelCord.context();
        if (context == null) {
            promise.reject("VENUS_EMOJI", "unavailable");
            return;
        }
        Thread worker = new Thread(() -> {
            File picked = null;
            try {
                JSONObject request = new JSONObject(json);
                picked = new File(request.optString("path", ""));
                String cacheDir = context.getCacheDir().getCanonicalPath() + File.separator;
                if (!picked.getCanonicalPath().startsWith(cacheDir) || !picked.isFile()) {
                    promise.reject("VENUS_EMOJI", "unreadable");
                    return;
                }
                if (picked.length() > MAX_FONT) {
                    promise.reject("VENUS_EMOJI", "too-large");
                    return;
                }
                Typeface typeface = looksLikeFont(picked) ? load(picked) : null;
                if (typeface == null) {
                    promise.reject("VENUS_EMOJI", "not-a-font");
                    return;
                }
                if (!drawsEmojis(typeface)) {
                    promise.reject("VENUS_EMOJI", "no-emojis");
                    return;
                }
                File folder = new File(context.getFilesDir(), FILES);
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    promise.reject("VENUS_EMOJI", "unreadable");
                    return;
                }
                File temporary = new File(folder, FONT_FILE + ".tmp");
                Files.copy(picked.toPath(), temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (!temporary.renameTo(new File(folder, FONT_FILE))) {
                    temporary.delete();
                    promise.reject("VENUS_EMOJI", "unreadable");
                    return;
                }
                String name = request.optString("name", "");
                if (name.length() > 120) name = name.substring(0, 120);
                Files.write(new File(folder, NAME_FILE).toPath(), name.getBytes(StandardCharsets.UTF_8));
                promise.resolve(info());
            } catch (Throwable t) {
                promise.reject("VENUS_EMOJI", "unreadable");
            } finally {
                try {
                    if (picked != null) picked.delete();
                } catch (Throwable ignored) {
                }
            }
        }, "AngelCord-Emoji-Import");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Called first by Discord's native image loader for "emoji://…" URIs: PNG bytes of the emoji
     * drawn with the phone's (or imported) font, or null to keep Discord's picture.
     */
    public static byte[] png(String uri) {
        if (!enabled || uri == null || !uri.startsWith("emoji://")) return null;
        String code = uri.substring(8);
        int q = code.indexOf('?');
        if (q >= 0) code = code.substring(0, q);
        if (code.isEmpty() || code.length() > 120) return null;
        byte[] known = pngs.get(code);
        if (known != null) return known;
        if (unsupported.containsKey(code)) return null;
        byte[] made;
        try {
            made = draw(code);
        } catch (Throwable t) {
            made = null;
        }
        if (made == null) {
            if (unsupported.size() < 4096) unsupported.put(code, true);
        } else if (pngs.size() < 2048) {
            pngs.put(code, made);
        }
        return made;
    }

    /** "1f469-200d-1f4bb" (hex code points) to the emoji text. */
    private static String text(String code) {
        StringBuilder out = new StringBuilder();
        for (String part : code.split("-")) {
            if (part.isEmpty()) continue;
            int point = Integer.parseInt(part, 16);
            if (!Character.isValidCodePoint(point)) return null;
            out.appendCodePoint(point);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static byte[] draw(String code) throws Exception {
        File folder = directory;
        File file = folder == null ? null : new File(folder, code.replaceAll("[^0-9a-fA-F-]", "") + ".png");
        if (file != null && file.isFile() && file.length() > 0) return Files.readAllBytes(file.toPath());
        String emoji = text(code);
        if (emoji == null) return null;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(imported != null ? imported : Typeface.DEFAULT);
        paint.setTextSize(SIZE * 0.8f);
        paint.setTextAlign(Paint.Align.CENTER);
        // Single-colour fonts draw in the paint colour; colour emoji fonts ignore it.
        paint.setColor(color != 0 ? color : Color.BLACK);
        if (!paint.hasGlyph(emoji)) return null;
        float width = paint.measureText(emoji);
        if (width > SIZE) paint.setTextSize(paint.getTextSize() * SIZE / width);
        Paint.FontMetrics m = paint.getFontMetrics();
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        byte[] bytes;
        try {
            new Canvas(bitmap).drawText(emoji, SIZE / 2f, SIZE / 2f - (m.ascent + m.descent) / 2f, paint);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null;
            bytes = out.toByteArray();
        } finally {
            bitmap.recycle();
        }
        if (file != null) {
            File temporary = new File(folder, file.getName() + "." + Thread.currentThread().getId() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                out.write(bytes);
            }
            if (!temporary.renameTo(file)) temporary.delete();
        }
        return bytes;
    }
}
