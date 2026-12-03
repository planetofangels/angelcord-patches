# Changelog

## 1.12.1 (2026-12-03)

### Bug Fixes

- **Discord - Fix link previews:** Default to KKTikTok and KKInstagram. Leave TikTok short links untouched and continue removing Instagram’s `igsh` and `igshid` when tracking cleanup is enabled.

## 1.12.0 (2026-12-03)

### Features

- **Discord - Strip location from JPEG uploads:** Remove GPS and other EXIF, XMP, and IPTC metadata before uploading, even below the compression limit. The setting is on by default and preserves photo orientation and the original file.
