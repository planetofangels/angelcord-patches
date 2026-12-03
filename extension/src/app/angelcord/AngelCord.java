package app.angelcord;

import android.content.Context;
import android.util.Log;

import app.angelcord.venus.SystemColors;
import app.angelcord.venus.SystemEmoji;
import app.angelcord.venus.SystemFont;

/** Entry point; runs inside Discord. */
@SuppressWarnings("unused")
public final class AngelCord {
    static final String TAG = "AngelCord";
    static volatile Context app;

    private AngelCord() {}

    /** Called first thing in MainApplication.onCreate. */
    public static void init(Context context) {
        Context a = context.getApplicationContext();
        app = a != null ? a : context;
        Settings.load(app);
        // Before anything is drawn: the ported "Use your phone's font" reads its setting once.
        try {
            SystemFont.init(app);
            SystemEmoji.init(app);
            SystemColors.init(app);
            SystemFont.hooked = SystemFont.enabled || SystemEmoji.imported != null;
        } catch (Throwable t) {
            log("font: " + t);
        }
        Health.check(app);
        SettingsActivity.addShortcut(app);
        // A start that lasts 20 seconds didn't crash: leave safe-mode counting (also reset by "JS ready").
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (!Loader.inSafeMode(app)) Loader.resetStarts(app);
            } catch (Throwable ignored) {
            }
        }, 20000);
    }

    /** Discord's application context, or null before MainApplication.onCreate. */
    public static Context context() {
        return app;
    }

    public static void log(String msg) {
        Log.i(TAG, msg);
    }
}
