package app.angelcord;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Rational;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import com.facebook.react.bridge.LifecycleEventListener;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Pop-out video window for "Keep media playing". When you leave Discord while a video plays, Discord
 * goes into picture-in-picture sized to that video, and its content is scaled so the video fills the
 * window. The player itself is never touched: a playing video is the one whose container keeps the
 * screen on (Discord sets that while playing, in chat and in the media viewer). Closing the window
 * pauses videos through MediaView's own lifecycle listener.
 */
@SuppressWarnings("unused")
public final class Pip {
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** MediaView lifecycle listeners seen (their onHostPause pauses the video). */
    private static final Map<Object, Boolean> listeners = Collections.synchronizedMap(new WeakHashMap<>());
    private static WeakReference<View> video;
    private static WeakReference<View> content;
    private static boolean ours;
    private static long exitedAt;
    private static volatile boolean pausing;

    private Pip() {}

    static boolean enabled() {
        return Settings.bool("backgroundAudio", false) && Settings.bool("backgroundAudio.pip", true);
    }

    /** From Media.keepVideo: remembers the listener; false while closing the window lets it pause. */
    static boolean listener(Object listener) {
        if (listener != null) listeners.put(listener, Boolean.TRUE);
        return !pausing;
    }

    /** MainActivity.onUserLeaveHint: true when AngelCord opened the window (Discord's call PiP is skipped). */
    public static boolean onUserLeaveHint(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 26 || !enabled()) return false;
        try {
            // In a call Discord's own picture-in-picture shows the call; never take it over.
            AudioManager audio = activity.getSystemService(AudioManager.class);
            if (audio != null && audio.getMode() == AudioManager.MODE_IN_COMMUNICATION) return false;
            if (activity.isInPictureInPictureMode()
                    || !activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false;
            View playing = findPlaying(activity.getWindow().getDecorView());
            if (playing == null) return false;
            Rect hint = new Rect();
            playing.getGlobalVisibleRect(hint);
            PictureInPictureParams.Builder params = new PictureInPictureParams.Builder()
                    .setAspectRatio(aspect(playing.getWidth(), playing.getHeight()));
            if (!hint.isEmpty()) params.setSourceRectHint(hint);
            if (Build.VERSION.SDK_INT >= 31) params.setSeamlessResizeEnabled(true);
            video = new WeakReference<>(playing);
            ours = activity.enterPictureInPictureMode(params.build());
            if (!ours) video = null;
            return ours;
        } catch (Throwable t) {
            AngelCord.log("pip: " + t);
            ours = false;
            return false;
        }
    }

    /** MainActivity.onPictureInPictureModeChanged: true when the window is AngelCord's. */
    public static boolean onPipModeChanged(Activity activity, boolean inPip) {
        if (!ours) return false;
        try {
            View root = activity.findViewById(android.R.id.content);
            if (inPip) {
                content = new WeakReference<>(root);
                // Once the window has its small size, fit the video to it; again on later layouts.
                root.addOnLayoutChangeListener(FIT);
                root.post(Pip::fit);
            } else {
                exitedAt = SystemClock.uptimeMillis();
                restore();
                // Expanding the window brings Discord back; closing it stops Discord (see onStop).
                main.postDelayed(() -> {
                    if (!activity.isInPictureInPictureMode()) ours = false;
                }, 1500);
            }
        } catch (Throwable t) {
            AngelCord.log("pip mode: " + t);
            restore();
        }
        return true;
    }

    /** MainActivity.onStop: stopped in (or right after) the window means it was closed, so pause. */
    public static void onStop(Activity activity) {
        if (!ours) return;
        boolean closed = activity != null && (activity.isInPictureInPictureMode()
                || SystemClock.uptimeMillis() - exitedAt < 1500);
        if (!closed) return;
        restore();
        ours = false;
        pauseVideos();
    }

    private static void pauseVideos() {
        ArrayList<Object> all;
        synchronized (listeners) {
            all = new ArrayList<>(listeners.keySet());
        }
        pausing = true;
        try {
            for (Object l : all) {
                try {
                    if (l instanceof LifecycleEventListener) ((LifecycleEventListener) l).onHostPause();
                } catch (Throwable ignored) {
                }
            }
        } finally {
            pausing = false;
        }
    }

    private static final View.OnLayoutChangeListener FIT = (v, l, t, r, b, ol, ot, or, ob) -> v.post(Pip::fit);

    /** Scales and moves Discord's content so the video fills the window. */
    private static void fit() {
        View root = content == null ? null : content.get();
        View v = video == null ? null : video.get();
        if (root == null || v == null || v.getWidth() == 0 || v.getHeight() == 0 || root.getWidth() == 0) return;
        root.setScaleX(1f);
        root.setScaleY(1f);
        root.setTranslationX(0f);
        root.setTranslationY(0f);
        int[] at = new int[2], base = new int[2];
        v.getLocationInWindow(at);
        root.getLocationInWindow(base);
        float x = at[0] - base[0], y = at[1] - base[1];
        float scale = Math.max(root.getWidth() / (float) v.getWidth(), root.getHeight() / (float) v.getHeight());
        root.setPivotX(0f);
        root.setPivotY(0f);
        root.setScaleX(scale);
        root.setScaleY(scale);
        // Centre the scaled video in the window.
        root.setTranslationX((root.getWidth() - v.getWidth() * scale) / 2f - x * scale);
        root.setTranslationY((root.getHeight() - v.getHeight() * scale) / 2f - y * scale);
    }

    private static void restore() {
        View root = content == null ? null : content.get();
        content = null;
        if (root == null) return;
        root.removeOnLayoutChangeListener(FIT);
        root.setScaleX(1f);
        root.setScaleY(1f);
        root.setTranslationX(0f);
        root.setTranslationY(0f);
    }

    /** The playing video: a shown view that keeps the screen on and holds a video surface. */
    private static View findPlaying(View view) {
        if (view == null || !view.isShown()) return null;
        if (view.getKeepScreenOn() && view.getWidth() > 0 && view.getHeight() > 0 && hasSurface(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findPlaying(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean hasSurface(View view) {
        if (view instanceof TextureView || view instanceof SurfaceView) return true;
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) if (hasSurface(g.getChildAt(i))) return true;
        }
        return false;
    }

    /** Android accepts 1:2.39 to 2.39:1. */
    private static Rational aspect(int w, int h) {
        double r = w / (double) h;
        if (r > 2.39) return new Rational(239, 100);
        if (r < 1 / 2.39) return new Rational(100, 239);
        return new Rational(w, h);
    }
}
