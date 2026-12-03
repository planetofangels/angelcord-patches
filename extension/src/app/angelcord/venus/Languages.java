package app.angelcord.venus;

import android.content.Context;

import com.facebook.react.bridge.Promise;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import app.angelcord.AngelCord;

/** Settings languages: assets/venus/i18n/<code>.json, read only when that language is used. */
final class Languages {
    private static final String PREFIX = "venus-i18n-v1:";
    private static final int MAX_BYTES = 1024 * 1024;

    private Languages() {}

    static boolean dispatch(String request, Promise promise) {
        String code = request.substring(PREFIX.length());
        if (!code.matches("[A-Za-z-]{1,10}")) {
            promise.reject("VENUS_I18N", "Unknown language");
            return true;
        }
        Context context = AngelCord.context();
        if (context == null) {
            promise.reject("VENUS_I18N", "Discord's files are unavailable");
            return true;
        }
        try (InputStream in = context.getAssets().open("venus/i18n/" + code + ".json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) {
                    promise.reject("VENUS_I18N", "Language file too big");
                    return true;
                }
            }
            promise.resolve(out.toString("UTF-8"));
        } catch (Throwable t) {
            promise.reject("VENUS_I18N", "Language unavailable");
        }
        return true;
    }
}
