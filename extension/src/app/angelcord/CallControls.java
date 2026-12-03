package app.angelcord;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import org.json.JSONObject;

/**
 * The call notification with Fake deafen, Fake mute and Mute mic buttons. JavaScript reports the
 * call state ("call:{...}"); a button press goes back to JavaScript as a "voice" event.
 */
final class CallControls {
    private static final String CHANNEL = "angelcord_call";
    private static final int ID = 0x4144;
    private static final String ACTION = "app.angelcord.VOICE";
    private static boolean registered;

    private CallControls() {}

    static void update(String json) {
        Context context = AngelCord.app;
        if (context == null) return;
        try {
            JSONObject s = new JSONObject(json);
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (!s.optBoolean("inCall")) {
                nm.cancel(ID);
                return;
            }
            register(context);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "AngelCord call controls",
                    NotificationManager.IMPORTANCE_LOW));
            boolean deaf = s.optBoolean("deaf"), mute = s.optBoolean("mute"), mic = s.optBoolean("mic");
            String shown = deaf ? "You look deafened" : mute ? "You look muted" : "Others see your real state";
            String text = shown + (mic ? " · your mic is muted" : " · your mic is on");
            if (mute && !mic) text += " (they may still hear you)";
            Notification n = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
                    .setContentTitle("AngelCord voice")
                    .setContentText(text)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .addAction(action(context, "deaf", deaf ? "Stop fake deafen" : "Fake deafen"))
                    .addAction(action(context, "mute", mute ? "Stop fake mute" : "Fake mute"))
                    .addAction(action(context, "mic", mic ? "Unmute mic" : "Mute mic"))
                    .build();
            nm.notify(ID, n);
        } catch (Throwable t) {
            AngelCord.log("call controls: " + t);
        }
    }

    private static Notification.Action action(Context context, String what, String title) {
        Intent intent = new Intent(ACTION).setPackage(context.getPackageName()).putExtra("what", what);
        PendingIntent pi = PendingIntent.getBroadcast(context, what.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, title, pi).build();
    }

    private static synchronized void register(Context context) {
        if (registered) return;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                String what = intent.getStringExtra("what");
                if (what != null) Bridge.emit("voice", what);
            }
        };
        IntentFilter filter = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        registered = true;
    }
}
