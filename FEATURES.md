# Features

AngelCord targets **Discord 356.11 - Stable** on Android. Open **Discord Settings → AngelCord** after installing.

## Morphe patch selection

| Patch | Selected by default | What it does |
| --- | --- | --- |
| AngelCord | Yes | Adds the AngelCord settings and in-app features. |
| Disable telemetry | Yes | Adds telemetry blocking and its runtime switch. |
| Timezone and region spoofing | Yes | Adds separate timezone and region overrides. |
| Media and calls | Yes | Supports background media, picture-in-picture, and music-quality Bluetooth. Explains why passkeys and security keys can fail in a re-signed Discord build. |
| Clone app | No | Installs a separate copy with its own sign-in and settings. Customize its name, package, icon color, and icon picture. The default name is AngelCord and the default package is `com.discord.angelcord`. |

## Privacy, calls and media

| Setting | Default | What it does |
| --- | --- | --- |
| Disable telemetry | On | Blocks supported Discord analytics, crash reports, performance and touch logging, AppsFlyer, and advertising and install identifiers. Requires the **Disable telemetry** patch. |
| Use Discord’s bundle from the APK | On | Keeps Discord on the JavaScript bundle shipped with the APK. |
| Timezone Discord sees | Phone default | Changes the timezone Discord sees. Requires **Timezone and region spoofing**. |
| Region Discord sees | Phone default | Changes the region sent with Discord requests. Requires **Timezone and region spoofing**. |
| Fake deafen and fake mute | Off | Adds call notification controls for fake deafen, fake mute, and real mic mute. |
| Mute my mic when fake deafen starts | On | Mutes your mic when you start fake deafen. Available when fake deafen and fake mute are enabled. |
| Strip location from JPEG uploads | On | Removes EXIF, XMP, and IPTC metadata before uploading, including below the compression limit. Keeps orientation and leaves the original file intact. |
| Random file names | Off | Generates random attachment names with an optional prefix and suffix and 4 to 32 random characters (10 by default). Keeps the extension. |

## In-app feature list

Open **AngelCord → Features** to configure these features, ported from Venus Patches 1.21.1.

### Messages

| Feature | What it does |
| --- | --- |
| Keep deleted messages | Keeps deleted messages in chat and preserves edit history in a searchable log. |
| Load full-quality images | Loads original images in chat and full screen. |
| Hide blocked or ignored messages | Removes the "blocked messages" and "ignored messages" rows from chat. |
| Translate messages | Shows messages in your language, using Google Translate. |
| Double-tap to reply | Double-tap to reply or edit your own message. Optional triple-tap deletes. |
| Skip delete confirmation | Deletes messages without confirmation. Deletion is permanent. |
| Skip pin confirmation | Pins and unpins messages without asking first. |
| Always trust links and files | Opens links and files without Discord's "Are you sure?" warnings. |
| Jump to first message | A button to jump to the start of any chat. |
| Favourite any image or video | Star any image or video to keep it in your GIF favourites. |
| Download voice messages | A Download button under each voice message saves it to your phone. |
| Keep media playing | Keeps voice messages and audio playing in the background. Videos open in picture-in-picture with no custom playback controls. Requires the Media and calls patch. |
| Banners in Do Not Disturb | New messages still pop up at the top while you're on Do Not Disturb, without a sound. |

### Sending

| Feature | What it does |
| --- | --- |
| Send Nitro stickers and emojis as links | Sends Nitro emojis and stickers as links that show as the image. |
| Bring back Tenor GIFs | Tenor GIFs show in Discord's GIF picker again. |
| Fix link previews | Rewrites supported links to preview services. Defaults to KKTikTok and KKInstagram. TikTok short links stay as pasted. Instagram cleanup removes `igsh` and `igshid` when enabled. |
| Send long messages | Type past the limit. Long messages are sent in parts. |
| Hide typing indicator | Others won't see when you're typing. |
| Show file sizes when attaching | Photos and videos in the picker show their size. |
| Compress big files | Compresses oversized photos, videos, and audio to fit the upload limit. |
| Reply without pinging | Replies start with the ping off, so nobody gets pinged unless you turn it on. |
| Tap mentions to open profiles | Tap an @mention in the message bar to see who it is. |
| Expand the message bar | A button in the corner of the message bar opens it up tall, so you can see more of what you type. |

### People

| Feature | What it does |
| --- | --- |
| Show owner and mod tags | Shows an Owner, Admin, Manager or Mod tag next to people's names in chat. |
| Listen along | Play what a friend is listening to on Spotify, from their profile. Needs Spotify Premium. |
| Alert when you're removed | Get a heads-up when a friend unfriends you, or a server kicks or bans you. |
| Show device indicators | Shows which devices people are on, next to their names. |
| Fix unknown mentions | Shows names instead of @unknown-user. |
| Copy profile bios | Hold a bio to select and copy it. |
| Show timeout duration | A tag next to timed-out people says how long until they can talk again. |
| HypeSquad house | Join or leave a HypeSquad house from here. |
| Custom idle time | Choose when Discord sets you to Idle, or never. |
| Mutual group DMs | Profiles show the group DMs you share with that person. |
| Leave group DMs silently | Leave group DMs without the "left the group" message. |
| User and server reviews | Read and write ReviewDB reviews on profiles and servers. |
| User activity notifications | Get notified when chosen people change status, type or message. |
| Account switcher | Switch between Discord accounts in one tap. |

### Servers

| Feature | What it does |
| --- | --- |
| Clone emojis and stickers | Tap a custom emoji or sticker in chat to add it to one of your servers. |
| Read all button | A button that marks servers and DMs as read. |
| Show hidden channels | Lists channels you cannot open with a lock icon. Their messages stay hidden. |
| Server info | Hold a server's icon to see its details, boosts and friends there. |
| Edit servers locally | Give any server your own name and icon. Only you see them. |
| Clean channel names | Removes emoji and symbols from channel names, and can show spaces instead of dashes. |
| Pause invites | Hold a server's icon to pause or resume its invites. Needs Manage Server. |
| Fast delete channels | Deletes channels without confirmation or from the channel menu. Deletion is permanent. |
| Preview servers without joining | Previews servers that allow it, using a server ID or invite link. |

### Appearance

| Feature | What it does |
| --- | --- |
| Use your phone's font | Uses your phone font or an imported font. Requires Android 9 or later. |
| Use your phone's emojis | In chat, reactions and the emoji picker, or from an emoji font you import. |
| Remove anything | Tap a button you never use to remove it, right where it is. |
| AngelCord button on profile bar | A shortcut to AngelCord next to the notifications bell. |
| Unlock app icons | Use any Discord app icon without Nitro. |
| Full-screen chat in landscape | Chat fills the screen sideways. Swipe from the left for servers and channels. |
| Unlock Nitro themes | Use Discord's gradient themes without Nitro, on this phone. |
| Material You colors | Colors Discord to match your wallpaper, in light and dark. |
| Custom themes | Install Revenge and Vendetta color themes from a link. |
| Icon packs | Replace Discord's icons with community icon packs or a custom pack. |

### Quests

| Feature | What it does |
| --- | --- |
| Complete Quests automatically | Completes supported video, Play, and timed Activity Quests. Shows an account-risk confirmation before enabling. |
| Complete badges automatically | Experimental automation for game-time and unique-game badges. Shows an account-risk confirmation before enabling. |

### Advanced

| Feature | What it does |
| --- | --- |
| Unlock Discord experiments | Adds Dev Tools to Settings, to try features Discord is still testing. |
| Voice channel options | Choose the volume, audio output and sounds for voice channels. |
| Keep Bluetooth audio clear in calls | Keeps Bluetooth headphones in music-quality mode and uses the phone mic for voice. Requires the Media and calls patch. |

## Settings and recovery

| Feature | What it does |
| --- | --- |
| Feature search | Finds feature switches by name or description. |
| Language | Changes the language used by AngelCord’s ported settings. Follows Discord’s language by default. |
| Backup and restore | Saves and restores ported feature settings using a file or the clipboard. |
| About | Shows the AngelCord version, feature counts, and status. Links to AngelCord’s changelog, issues, and source code. |
| Debug logging | Off by default. Enable in About to record diagnostic activity, then copy, export, or clear the logs there. |
| Safe mode | Disables the AngelCord script after three failed starts. Long-press the Discord launcher icon and open AngelCord settings to retry. |
