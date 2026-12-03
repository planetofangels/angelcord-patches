package app.angelcord;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

/**
 * Native media features.
 *
 * Bluetooth music quality in calls (Venus switch "noHandsfree"): Bluetooth headphones have two modes, A2DP
 * (music quality, playback only) and hands-free/SCO (a narrow two-way line that sounds muffled).
 * Discord switches them to hands-free for every call by entering call mode
 * (MODE_IN_COMMUNICATION) and starting SCO. While the switch is on and A2DP headphones are
 * connected, those AudioManager calls are skipped, so sound stays in music quality and the
 * phone's own microphone picks up your voice. Otherwise every call goes to Android unchanged.
 *
 * Keep media playing (Venus switches "backgroundMedia", "backgroundMediaAudio", "backgroundMediaVideo"): Discord pauses voice messages when it goes to the
 * background; with the switch on they keep playing.
 */
@SuppressWarnings("unused")
public final class Media {
    private Media() {}

    private static boolean keepA2dp(AudioManager manager) {
        if (!VenusPrefs.bool("noHandsfree", false)) return false;
        try {
            for (AudioDeviceInfo d : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void leaveCallMode(AudioManager manager) {
        try {
            if (manager.getMode() == AudioManager.MODE_IN_COMMUNICATION) manager.setMode(AudioManager.MODE_NORMAL);
        } catch (Throwable ignored) {
        }
    }

    /** Replaces AudioManager.setMode in Discord's code. */
    public static void setMode(AudioManager manager, int mode) {
        if (mode == AudioManager.MODE_IN_COMMUNICATION && keepA2dp(manager)) {
            leaveCallMode(manager);
            return;
        }
        manager.setMode(mode);
    }

    /** Replaces AudioManager.startBluetoothSco in Discord's code (Android 12 and older). */
    public static void startBluetoothSco(AudioManager manager) {
        if (keepA2dp(manager)) {
            leaveCallMode(manager);
            return;
        }
        manager.startBluetoothSco();
    }

    /** Replaces AudioManager.setCommunicationDevice (Android 13+): the hands-free device is refused, others pass. */
    public static boolean setCommunicationDevice(AudioManager manager, AudioDeviceInfo device) {
        if (device != null && device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && keepA2dp(manager)) {
            leaveCallMode(manager);
            return false;
        }
        return manager.setCommunicationDevice(device);
    }

    /** "Keep media playing" with its video switch on (Discord → Settings → AngelCord → Features). */
    static boolean videoOn() {
        return VenusPrefs.bool("backgroundMedia", false) && VenusPrefs.bool("backgroundMediaVideo", true);
    }

    /** Called at the start of MediaView's onHostPause ([listener] is the listener); true keeps the video playing. */
    public static boolean keepVideo(Object listener) {
        return Pip.listener(listener) && videoOn();
    }

    /** Called at the start of AudioPlayerModule.pauseCurrentPlayer; true skips the pause. */
    public static boolean keepAudio(boolean storePauseState) {
        // storePauseState is true when Discord pauses because the app went to the background.
        return storePauseState && VenusPrefs.bool("backgroundMedia", false) && VenusPrefs.bool("backgroundMediaAudio", true);
    }
}
