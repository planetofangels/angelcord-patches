package app.angelcord;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/** Tells you AngelCord skipped its script because Discord failed to start with it several times. */
final class SafeMode {
    private static final String CHANNEL = "angelcord_health";
    private static final int ID = 0x4153;
    private static boolean shown;

    private SafeMode() {}

    static synchronized void notify(Context context) {
        if (shown) return;
        shown = true;
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "AngelCord", NotificationManager.IMPORTANCE_DEFAULT));
            Intent open = new Intent(Intent.ACTION_VIEW).setClassName(context, SettingsActivity.class.getName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String text = "Discord didn't finish starting with AngelCord " + Loader.SAFE_MODE_AFTER
                    + " times, so AngelCord's features are off for now. Privacy patches still work. Tap to try again.";
            nm.notify(ID, new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle("AngelCord safe mode")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build());
        } catch (Throwable t) {
            AngelCord.log("safe mode notice: " + t);
        }
    }
}
