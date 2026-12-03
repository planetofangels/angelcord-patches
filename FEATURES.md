# Features

AngelCord targets **Discord 356.11 - Stable** on Android. Open **Discord Settings → AngelCord** after installing. Morphe shows the patch selection before you build the APK.

## Privacy, calls and media

| Setting | Default | What it does |
| --- | --- | --- |
| Disable telemetry | On | Blocks supported Discord analytics, crash reports, performance and touch logging, AppsFlyer, and advertising and install identifiers. Requires the **Disable telemetry** patch. |
| Use Discord’s bundle from the APK | On | Keeps Discord on the JavaScript bundle shipped with the APK. |
| Timezone and region | Phone defaults | Overrides the timezone or region Discord sees. Requires **Timezone and region spoofing**. |
| Fake deafen and fake mute | Off | Adds call notification controls for fake deafen, fake mute, and real mic mute. |
| Strip location from JPEG uploads | On | Removes EXIF, XMP, and IPTC metadata before uploading, including below the compression limit. Keeps orientation and leaves the original file intact. |
| Random file names | Off | Generates random attachment names with an optional prefix and suffix while keeping the file extension. |

The **Media and calls** patch supports music-quality Bluetooth in calls and background voice-message playback. The launcher shortcut opens AngelCord settings even in safe mode.

## Features page

Most features in this section were ported from Venus Patches 1.21.1. Open **AngelCord → Features** to configure them.

| Group | Features |
| --- | --- |
| Messages | Keep deleted messages and edit history, hide blocked or ignored messages, translate messages, double-tap gestures, load full-quality images, skip delete or pin confirmation, download voice messages, jump to the first message, and favorite images or videos. |
| Sending | Send Nitro emojis and stickers as links, bring back Tenor GIFs, fix link previews, split long messages, hide your typing indicator, show attachment sizes, tap mentions to open profiles, expand the composer, compress large uploads, and reply with pings off. |
| People | Device indicators, owner and moderator tags, removal alerts, readable unknown mentions, copy profile bios, silently leave group DMs, show timeout duration, ReviewDB reviews, activity notifications, account switching, Spotify Listen Along, HypeSquad, custom idle time, and mutual group DMs. |
| Servers | Mark all as read, list hidden channels, view server info, rename or re-icon servers locally, clone emojis and stickers, clean channel names, preview eligible servers, pause invites, and fast channel deletion. |
| Appearance | Phone or imported fonts and emojis, Material You colors, custom themes, icon packs, app icons, Nitro themes, hide interface elements, a profile-bar settings shortcut, and full-screen landscape chat. |
| Media and advanced | Keep media playing, banners in Do Not Disturb, voice channel options, always trust links and files, and unlock experiments. Background video uses picture-in-picture with no custom playback controls. |
| Quests and badges | Optional Quest and badge automation. These features show an account-risk confirmation before enabling. |

AngelCord settings also include language selection and backup and restore for ported features.

## Clone app

Enable **Clone app** in Morphe to install a separate copy. It defaults to `com.discord.angelcord` and supports a custom name, package, icon color, and icon picture. It starts signed out and keeps its own settings.
