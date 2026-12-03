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
        final boolean enabledByDefault;
        final List<Option> options;

        Feature(String id, String category, String title, String summary, boolean enabledByDefault, Option... options) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.summary = summary;
            this.enabledByDefault = enabledByDefault;
            this.options = Arrays.asList(options);
        }
    }

    private static Option sw(String key, String title, String summary, boolean fallback) {
        return new Option(key, Kind.SWITCH, title, summary, fallback);
    }

    /** Features whose switches live here; everything else is on Discord → Settings → AngelCord → Features. */
    static final List<Feature> ALL = Arrays.asList(
            new Feature("fakeVoice", "Calls", "Fake deafen and fake mute",
                    "Change what others see of your mic and headphones during a call. Controls appear in a "
                            + "notification while you're in a call. Fake deafen: you look deafened but still hear. "
                            + "Fake mute: you look muted but your mic keeps sending. Mute mic: really mutes you.", false,
                    sw("muteOnDeafen", "Mute my mic when fake deafen starts",
                            "Recommended. You can unmute with Mute mic in the notification.", true)),
            new Feature("anonFiles", "Files", "Random file names",
                    "Files you send get a random name instead of the one on your phone. The file type stays.", false,
                    new Option("prefix", Kind.TEXT, "Prefix", "Text before the random part. Dots and slashes are removed.", ""),
                    new Option("suffix", Kind.TEXT, "Suffix", "Text after the random part, before the file type.", ""),
                    new Option("length", Kind.NUMBER, "Random characters", "4 to 32.", 10)),
            new Feature("stripPhotoLocation", "Files", "Strip location from JPEG uploads",
                    "Removes EXIF, XMP and IPTC metadata while keeping the photo's orientation. The original stays on your phone.", true)
    );

    private Features() {}
}
