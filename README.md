# AngelCord

Privacy controls, appearance options, and everyday improvements for Discord on Android, installed with Morphe. Tested with **Discord 356.11 - Stable** (APKM).

[![Add to Morphe](https://img.shields.io/badge/Add%20to%20Morphe-5865F2?style=for-the-badge)](https://morphe.software/add-source?github=planetofangels/angelcord-patches&name=AngelCord)

[Features](FEATURES.md) · [Changelog](CHANGELOG.md) · [Releases](https://github.com/planetofangels/angelcord-patches/releases) · [Issues](https://github.com/planetofangels/angelcord-patches/issues)

## Install

1. Install [Morphe Manager](https://github.com/MorpheApp/morphe-manager/releases).
2. Tap **Add to Morphe** on your Android device. If the remote source is unavailable, import an AngelCord `.mpp` from Releases or your local build using **Sources → + → Local**.
3. Select the original Discord **356.11 - Stable** APKM. Apply the default patches, or enable **Clone app** to install AngelCord alongside Discord.
4. Patch and install. Open **Discord Settings → AngelCord** to find **Privacy, calls and media** and **Features**.

Use the same signing key for updates. If Android rejects an update because the signatures differ, **Clone app** lets you keep the existing Discord installation.

## Build from source

Set `MORPHE_JAR` to your Morphe desktop JAR and `ANDROID_HOME` to your Android SDK. See [Repository Guidelines](AGENTS.md) for SDK versions and device checks.

```sh
./build.sh
node tests/js-harness.cjs patches/src/main/resources/angelcord/angelcord.js
```

The build produces `build/angelcord-<version>.mpp`.

## Credits and license

AngelCord ports features and translations from [Venus Patches by VenusIsJaded and contributors](https://github.com/VenusIsJaded/Venus-Patches). See [NOTICE](NOTICE) for upstream credits and [LICENSE](LICENSE) for GPL-3.0 terms.
