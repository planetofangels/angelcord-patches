package app.angelcord;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Launch check. At patch time every patch records here whether it found its target
 * ("ok:<id>") or not ("fail:<id>"). If anything failed, the app shows a notification on launch
 * so a broken block after an update doesn't go unnoticed.
 */
@SuppressWarnings("unused")
public final class Health {
    private static final String CHANNEL = "angelcord_health";
    private static final int NOTICE_ID = 0x4143;

    private static final List<String> records = new ArrayList<>();
    private static volatile int dropped;

    private Health() {}

    /** The patcher inserts one record(...) call per patch here. Don't call record() elsewhere. */
    static void registerAll(String unused) {
    }

    static void record(String entry) {
        records.add(entry);
    }

    /** Called each time a tracking request is blocked. */
    static void blocked(String what) {
        int n = ++dropped;
        if (n <= 3 || n % 25 == 0) Log.i(AngelCord.TAG, "blocked " + what + " (total " + n + ")");
    }

    /** Names of the patches that failed, for the settings page. */
    static final List<String> failed = new ArrayList<>();

    static void check(Context context) {
        records.clear();
        registerAll(null);

        List<String> failed = new ArrayList<>();
        int ok = 0;
        for (String r : records) {
            if (r.startsWith("ok:")) ok++;
            else if (r.startsWith("fail:")) failed.add(r.substring(5));
        }
        Health.failed.clear();
        Health.failed.addAll(failed);
        Log.i(AngelCord.TAG, "patches active: " + ok + ", failed: " + failed);
        if (failed.isEmpty()) return;

        String text = "Not working: " + String.join(", ", failed)
                + ". The app may have changed; update the AngelCord.";
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "AngelCord", NotificationManager.IMPORTANCE_DEFAULT));
            Notification n = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle("AngelCord patch problem")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTICE_ID, n);
        } catch (Throwable t) {
            Log.e(AngelCord.TAG, "could not post warning", t);
        }
    }
}
