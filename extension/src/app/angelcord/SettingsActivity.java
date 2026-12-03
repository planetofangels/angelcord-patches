package app.angelcord;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Process;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * AngelCord settings. A plain Android screen, so it keeps working whatever Discord changes in its
 * own UI. Opened from the launcher shortcut "AngelCord settings" (long-press the Discord icon).
 */
public final class SettingsActivity extends Activity {
    private JSONObject settings;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (AngelCord.app == null) AngelCord.init(getApplicationContext());
        try {
            settings = new JSONObject(Settings.json());
        } catch (Throwable t) {
            settings = new JSONObject();
        }
        setTitle("Privacy, calls and media");
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        list.setPadding(pad, pad, pad, dp(48));
        scroll.addView(list);
        setContentView(scroll);
        build();
    }

    private void build() {
        list.removeAllViews();

        text("All other AngelCord features, including Bluetooth and Keep media playing, are in Discord: "
                + "Settings → AngelCord → Features.", 13, false);

        header("Privacy");
        boolean telemetryOff = settings.optBoolean("disableTelemetry", true);
        switchRow("Disable telemetry",
                "Blocks analytics, crash reports, performance and touch logging, AppsFlyer, the advertising ID "
                        + "and the install referrer.",
                telemetryOff, on -> {
                    if (on) {
                        put("disableTelemetry", true);
                        return true;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Turn telemetry back on?")
                            .setMessage("Discord will again receive usage analytics (what you open and tap), crash "
                                    + "reports with device details and logs, performance stats, your advertising ID "
                                    + "and how you installed the app (AppsFlyer).\n\nRestart Discord afterwards.")
                            .setPositiveButton("Turn on telemetry", (d, w) -> { put("disableTelemetry", false); build(); })
                            .setNegativeButton("Keep it blocked", (d, w) -> build())
                            .setOnCancelListener(d -> build())
                            .show();
                    return false;
                });
        pickerRow("Timezone Discord sees", "spoofTimeZone", timeZones());
        pickerRow("Region Discord sees", "spoofRegion", regions());

        String category = null;
        for (Features.Feature f : Features.ALL) {
            if (!f.category.equals(category)) {
                category = f.category;
                header(category);
            }
            boolean on = settings.optBoolean(f.id, f.enabledByDefault);
            switchRow(f.title, f.summary, on, value -> {
                put(f.id, value);
                build();
                return true;
            });
            if (on) for (Features.Option o : f.options) optionRow(f, o);
        }

        header("Advanced");
        switchRow("Use Discord's bundle from the APK",
                "Ignore Discord's over-the-air JavaScript updates and run the one shipped in this APK, which "
                        + "AngelCord's features were checked against. Recommended.",
                settings.optBoolean("pinBundle", true), v -> { put("pinBundle", v); return true; });

        header("Status");
        if (Loader.inSafeMode(this)) {
            text("Safe mode: Discord didn't finish starting with AngelCord's features "
                    + Loader.SAFE_MODE_AFTER + " times, so they're off. Privacy patches still work.", 14, true);
            Button retry = new Button(this);
            retry.setText("Try AngelCord features again");
            retry.setOnClickListener(v -> { Loader.resetStarts(this); restart(); });
            list.addView(retry);
        }
        List<String> failed = new ArrayList<>(Health.failed);
        text(failed.isEmpty() ? "All patches applied." : "Not working after a Discord update: " + String.join(", ", failed),
                14, false);
        Button restart = new Button(this);
        restart.setText("Restart Discord");
        restart.setOnClickListener(v -> restart());
        list.addView(restart);
        text("Feature switches apply right away while Discord is running. Telemetry, timezone and region "
                + "need a restart to fully apply.", 12, false);
    }

    // ---- rows ----

    interface Change { boolean apply(boolean value); }

    private void header(String title) {
        TextView t = text(title, 13, true);
        t.setPadding(0, dp(20), 0, dp(6));
        t.setTextColor(0xFF5865F2);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        list.addView(t);
        return t;
    }

    private void switchRow(String title, String summary, boolean on, Change change) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        texts.addView(t);
        if (summary != null) {
            TextView s = new TextView(this);
            s.setText(summary);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            s.setAlpha(0.7f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, value) -> {
            if (!change.apply(value)) b.setChecked(!value);
        });
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        list.addView(row);
    }

    private void optionRow(Features.Feature f, Features.Option o) {
        String key = f.id + "." + o.key;
        if (o.kind == Features.Kind.SWITCH) {
            boolean on = settings.optBoolean(key, (Boolean) o.fallback);
            switchRow("    " + o.title, o.summary == null ? null : "    " + o.summary, on, v -> { put(key, v); return true; });
            return;
        }
        String current = settings.has(key) ? settings.opt(key).toString() : String.valueOf(o.fallback);
        TextView row = text("    " + o.title + ": " + (current.isEmpty() ? "(none)" : current), 15, false);
        row.setPadding(0, dp(8), 0, dp(8));
        row.setOnClickListener(v -> {
            EditText input = new EditText(this);
            input.setText(current);
            input.setInputType(o.kind == Features.Kind.NUMBER ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
            new AlertDialog.Builder(this)
                    .setTitle(o.title)
                    .setMessage(o.summary)
                    .setView(input)
                    .setPositiveButton("Save", (d, w) -> {
                        String value = input.getText().toString();
                        if (o.kind == Features.Kind.NUMBER) {
                            try {
                                put(key, Integer.parseInt(value.trim()));
                            } catch (NumberFormatException e) {
                                put(key, o.fallback);
                            }
                        } else {
                            put(key, value);
                        }
                        build();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
    }

    /** A setting picked from a list; the first entry ("Off") stores "". */
    private void pickerRow(String title, String key, String[] values) {
        String current = settings.optString(key, "");
        TextView row = text(title + ": " + (current.isEmpty() ? "Off (your phone's)" : current), 16, false);
        row.setPadding(0, dp(10), 0, dp(10));
        row.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(values, (d, which) -> {
                    put(key, which == 0 ? "" : values[which]);
                    build();
                })
                .show());
    }

    private static String[] timeZones() {
        List<String> ids = new ArrayList<>(Arrays.asList(TimeZone.getAvailableIDs()));
        ids.removeIf(id -> !id.contains("/") || id.startsWith("Etc/") || id.startsWith("SystemV/"));
        ids.add(0, "UTC");
        ids.add(0, "Off");
        return ids.toArray(new String[0]);
    }

    private static String[] regions() {
        List<String> tags = new ArrayList<>();
        for (Locale l : Locale.getAvailableLocales()) {
            if (!l.getCountry().isEmpty() && l.getVariant().isEmpty() && l.getScript().isEmpty()) tags.add(l.toLanguageTag());
        }
        tags.sort(String::compareTo);
        tags.add(0, "en-US");
        tags.add(0, "Off");
        return tags.toArray(new String[0]);
    }

    // ---- saving ----

    private void put(String key, Object value) {
        try {
            settings.put(key, value);
        } catch (Throwable ignored) {
        }
        Settings.save(settings.toString());
        try {
            Bridge.emit("settings", new JSONObject(Settings.json()));
        } catch (Throwable ignored) {
        }
    }

    private void restart() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
        }
        finishAffinity();
        Process.killProcess(Process.myPid());
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Adds the "AngelCord settings" launcher shortcut. */
    static void addShortcut(Context context) {
        try {
            android.content.pm.ShortcutManager sm = context.getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) return;
            Intent intent = new Intent(Intent.ACTION_VIEW).setClassName(context, SettingsActivity.class.getName());
            android.content.pm.ShortcutInfo info = new android.content.pm.ShortcutInfo.Builder(context, "angelcord_settings")
                    .setShortLabel("AngelCord")
                    .setLongLabel("AngelCord settings")
                    .setIcon(android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_preferences))
                    .setIntent(intent)
                    .build();
            sm.addDynamicShortcuts(java.util.Collections.singletonList(info));
        } catch (Throwable t) {
            AngelCord.log("shortcut: " + t);
        }
    }
}
