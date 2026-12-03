# Repository Guidelines

## Project Structure

AngelCord provides Morphe patches for Discord on Android. The documented test target is Discord 356.11 Stable.

- `patches/src/main/kotlin/app/angelcord/patches/` contains Kotlin patch definitions and shared fingerprint helpers.
- `extension/src/app/angelcord/` contains the Java runtime extension, including the settings and JavaScript bridge. `extension/stubs/` holds compile-time React Native stubs.
- `patches/src/main/resources/angelcord/js/` contains the JavaScript core and feature files. `vendor/` holds the upstream Venus bootstrap and translations. `scripts/port_venus.py` and `scripts/venus-map.json` control the port.
- `tests/js-harness.cjs` exercises the generated bundle against fake Metro modules.

## Build and Development

- `./build.sh` generates the JavaScript bundle, compiles the patches and extension, and packages `build/angelcord-<version>.mpp`. Use JDK 21, Python 3, Android build-tools 36.0.0, and platform `android-37.0`. Set `ANDROID_HOME` and `MORPHE_JAR` if the defaults in `build.sh` do not match your setup.
- `./gradlew :patches:jar` builds the Kotlin patch JAR. Use `./build.sh` for the installable Morphe patch bundle.

## Coding Style

Use four-space indentation in Kotlin, Java, and JavaScript. Match PascalCase Kotlin and Java filenames and kebab-case JavaScript feature filenames. Identify native targets by stable APIs or strings and Metro modules by source paths or exports. Edit source files or port scripts and regenerate `angelcord.js` and `js/venus.js` through the build. Keep patches independently selectable where practical.

## Testing

After building, run `node tests/js-harness.cjs patches/src/main/resources/angelcord/angelcord.js`. Name new harness checks after the behavior they verify. For Android changes, verify the patched APK on the exact Discord build under test, check signing compatibility before installing over an existing copy, and exercise the affected feature on-device.

## Commits and Pull Requests

Use short, descriptive commit subjects like `Remove View raw data`. In pull requests, describe the behavior change, link relevant issues, and report build, harness, and on-device results separately. Include screenshots for visible settings changes when they help reviewers.

## Porting and Version Checks

- Ported Venus features come from `vendor/venus-bootstrap.js`. Change feature flags and overrides in `scripts/port_venus.py`, then run `python3 scripts/port_venus.py`. Do not edit `patches/src/main/resources/angelcord/js/venus.js` by hand.
- `scripts/check_exports.py <index.android.bundle> vendor/venus-bootstrap.js scripts/venus-map.json` checks every Discord export the ported code uses against a new bundle. Run it when Discord's version changes.
- Bump `version` in `gradle.properties` for every build that changes behavior; the `.mpp` name follows it.

## Device Testing

- Patch the exact APK with `java -jar <morphe-jar> patch --patches build/angelcord-<version>.mpp -o build/device/discord-angelcord.apk <discord.apkm>`. Morphe creates a signing key when `--keystore` is omitted; reuse the same key for every install or updates will fail.
- Check startup with `adb logcat -s AngelCord`: expect `script loaded`, `JS ready`, and `patches active: N, failed: []`. A line `AngelCord status: {...}` (logged about 15 s after start) shows whether the JS-to-native bridge and feature modules came up.
- Safe mode (three failed starts) disables the script; the launcher shortcut's settings screen has a retry button.

## Feature documentation and releases

- Keep the complete user-facing feature inventory in [FEATURES.md](FEATURES.md), with one entry per selectable Morphe patch and in-app feature. Add every new feature there in the same change. Update or remove its entry when its name, behavior, default, availability, or compatibility changes. Check the inventory against the patch definitions, AngelCord settings, and enabled Venus feature flags.
- Record user-visible changes in [CHANGELOG.md](CHANGELOG.md). Use newest-first `## VERSION (YYYY-MM-DD)` headings, sections such as `### Features` or `### Bug Fixes`, and bullets such as `- **Discord - Feature name:** Describe the change.` Include the version's notes in its GitHub Release.
- Build the matching `.mpp` and attach it to the GitHub Release tagged `v<version>`. Morphe's Add Source link reads `patches-bundle.json` in the root of `main` and fetches `CHANGELOG.md` from the same branch. Update the manifest for the published release with `version` (without `v`), `download_url` (the `.mpp` asset), `page_url`, `created_at` (UTC ISO date and time without an offset), and `description`. Verify the manifest and asset are publicly reachable and import the source in Manager.

## Repository Rules

- Keep personal data, APKs, keystores and logs out of git (see `.gitignore`).
- Commits in this repo carry no Co-Authored-By trailer unless the user asks for one.
