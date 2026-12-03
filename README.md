# AngelCord

Morphe patches for Discord on Android (tested target: 356.11 - Stable). Rewrite of Venus Patches.

## How it works

- **Native patches** (`patches/src/main/kotlin/app/angelcord/patches/`) find their targets by stable
  names (React Native module methods, SDK APIs) and strings, never by obfuscated class names.
- **JavaScript** (`patches/src/main/resources/angelcord/js/`) is evaluated right before Discord's own
  bundle (`Loader.kt` hooks every `JSBundleLoader.loadScript`). The Hermes bundle is not modified, so
  over-the-air Discord updates keep working. Features find Discord's modules by their props when
  Metro initializes them (`core/00-core.js`), not by module ID.
- **Settings** are in one place: Discord → Settings → AngelCord. Features has the ported features;
  "Privacy, calls and media" opens AngelCord's native screen (`SettingsActivity`) for telemetry,
  timezone/region, fake deafen/mute, Bluetooth, background media and file names. The same screen is
  also a launcher shortcut (long-press the Discord icon), which works in safe mode.
- **JS ↔ native**: JS sends `angelcord:...` messages through `TTIManagerModule.logToDevice`; native
  answers with `angelcord` device events (`Bridge.java`).

## Patches

| Patch | What it does |
| --- | --- |
| AngelCord | Loader, settings screen, features. |
| Disable telemetry | On by default, switchable in settings (with a warning). Stubs crash reporting, Sentry, jank/TTI/touch logging, AppsFlyer, advertising ID and install referrer; empties Sentry DSNs; points `/science`, `/track`, `/metrics` and tracker hosts at `blocked.invalid` (JS requests), and fails the same requests from native code in OkHttp's interceptor. |
| Timezone and region spoofing | Settings → Privacy. Java `TimeZone`/`Locale` defaults, `X-Discord-Timezone` and `system_locale` in `X-Super-Properties`. |
| Media and calls | Switches for music-quality Bluetooth in calls and background voice messages; clearer passkey error. |
| Clone app | Off by default. Installs a second copy with its own package name, app name, icon color and picture. |

Features (all off until switched on): Hide that you're typing, Replies don't ping by default,
Random file names (prefix/suffix/length), Skip "Are you sure?" (delete/pin), Open links and files
without warnings, Full-quality images, Leave group chats silently, Fake deafen and fake mute
(controls in a call notification), Music-quality Bluetooth in calls, Keep voice messages playing,
Unlock Discord experiments.

## Ported Venus features

Most features come from Venus Patches 1.21.1 (`vendor/venus-bootstrap.js`), converted by
`scripts/port_venus.py` into `js/venus.js`. Venus found Discord modules by numeric IDs pinned to
351.11; the port finds them by **source path** (Discord's `fileFinishedImporting` calls) or export
names, with `scripts/venus-map.json` translating Venus IDs. Their settings are on the **AngelCord**
page inside Discord (the button on your profile bar), in 30 languages. Native parts are in
`extension/src/app/angelcord/venus/` (phone font, file compression, languages) and reach the JS
through Discord's `FileModule` (`VenusNative.kt`).

Native parts re-targeted for Discord 356: phone emojis (the `emoji://` image loader), Material You
(the native color saturation function), the Quest desktop agent (the merged OkHttp User-Agent
interceptor) and background videos (MediaView's lifecycle listener) are all found by strings or
API use, not names. Quests are marked Risky and ask before turning on.

Keep media playing pops playing videos out into picture-in-picture by scaling Discord's own screen;
it has no play/skip buttons or media notification (Discord 356 moved its player internals). Removed: bulk delete, message highlights, send audio as
voice, edit without "(edited)", delete without a trace, local edits, pastel names, platform spoof,
badge farming.

## Build

```sh
./build.sh   # -> build/angelcord-<version>.mpp (runs at low priority)
```

Test the JS core and features without a phone (fakes Metro modules):

```sh
node tests/js-harness.cjs patches/src/main/resources/angelcord/angelcord.js
```
