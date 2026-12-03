package app.angelcord;

import java.util.Arrays;
import java.util.List;

/**
 * What the settings screen shows. Each feature's on/off key is its id; options are stored as
 * "id.option". The JavaScript features read the same keys.
 */
final class Features {
    enum Kind { SWITCH, TEXT, NUMBER }

    static final class Option {
        final String key, title, summary;
        final Kind kind;
        final Object fallback;

        Option(String key, Kind kind, String title, String summary, Object fallback) {
            this.key = key;
            this.kind = kind;
            this.title = title;
            this.summary = summary;
            this.fallback = fallback;
        }
    }

    static final class Feature {
        final String id, category, title, summary;
        final List<Option> options;

        Feature(String id, String category, String title, String summary, Option... options) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.summary = summary;
            this.options = Arrays.asList(options);
        }
    }

    private static Option sw(String key, String title, String summary, boolean fallback) {
        return new Option(key, Kind.SWITCH, title, summary, fallback);
    }

    static final List<Feature> ALL = Arrays.asList(
            new Feature("hideTyping", "Sending", "Hide that you're typing",
                    "Others don't see \"is typing…\" while you write."),
            new Feature("replyNoPing", "Sending", "Replies don't ping by default",
                    "New replies start with the @ ping switched off. You can still turn it on per reply.",
                    sw("servers", "In servers", null, true),
                    sw("groups", "In group chats", null, true),
                    sw("keepWhenMentioned", "Keep the ping when they pinged you", null, false)),
            new Feature("anonFiles", "Sending", "Random file names",
                    "Files you send get a random name instead of the one on your phone. The file type stays.",
                    new Option("prefix", Kind.TEXT, "Prefix", "Text before the random part. Dots and slashes are removed.", ""),
                    new Option("suffix", Kind.TEXT, "Suffix", "Text after the random part, before the file type.", ""),
                    new Option("length", Kind.NUMBER, "Random characters", "4 to 32.", 10)),
            new Feature("skipConfirm", "Messages", "Skip \"Are you sure?\"",
                    "No confirmation when deleting or pinning messages. Other dialogs (leaving, banning) stay.",
                    sw("deletes", "When deleting a message", null, true),
                    sw("pins", "When pinning or unpinning", null, true)),
            new Feature("alwaysTrust", "Messages", "Open links and files without warnings",
                    "No \"Leaving Discord\" or suspicious-file warnings.",
                    sw("links", "Links", null, true),
                    sw("files", "Files", null, true)),
            new Feature("fullImages", "Messages", "Full-quality images",
                    "Loads the original picture instead of Discord's compressed copy. Uses more data.",
                    sw("avatars", "Sharper profile pictures and banners", null, true),
                    sw("gifs", "Also original GIFs", "Can use a lot of data.", false)),
            new Feature("silentLeave", "People", "Leave group chats silently",
                    "Leaving a group chat doesn't post \"left the group\"."),
            new Feature("fakeVoice", "Voice", "Fake deafen and fake mute",
                    "Change what others see of your mic and headphones during a call. Controls appear in a "
                            + "notification while you're in a call. Fake deafen: you look deafened but still hear. "
                            + "Fake mute: you look muted but your mic keeps sending. Mute mic: really mutes you.",
                    sw("muteOnDeafen", "Mute my mic when fake deafen starts",
                            "Recommended. You can unmute with Mute mic in the notification.", true))
,
            new Feature("bluetoothA2dp", "Voice", "Music-quality Bluetooth in calls",
                    "Keeps Bluetooth headphones out of the muffled hands-free mode during calls. Your phone's own "
                            + "microphone is used instead of the headphones'."),
            new Feature("backgroundAudio", "Voice", "Keep media playing",
                    "Voice messages and videos keep playing when you leave Discord or turn off the screen.",
                    sw("pip", "Pop out playing videos",
                            "Leaving Discord while a video plays shows it in a small window. Not during calls.", true)),
            new Feature("experiments", "Advanced", "Unlock Discord experiments",
                    "Shows Discord's Dev Tools and Experiments pages in Discord's settings. Only on this phone. "
                            + "Changing experiments can break things; reopen Discord after switching this off.")
    );

    private Features() {}
}
