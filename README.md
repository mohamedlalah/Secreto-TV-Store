# Secreto TV Store

![Secreto TV Store](branding/png/social-preview-1280x640.png)

**Discover. Install. Update.**

An app store for Android TV and Google TV by SecretoTools. It offers a short, reviewed list of TV apps, installs them
from their developers' official releases, checks every file before installing it, and keeps the apps up to date.

> Status: **1.0.0 in preparation.** The release waits on production keys, the signed production catalog and device
> tests (see [RELEASE_NOTES.md](RELEASE_NOTES.md)). Debug builds use a TEST-ONLY catalog.


## What it does
- **Official SecretoTools Apps** first: the owner's TV apps. Apps published on Google Play open their Play listing
  (or "Open" when installed); the store never downloads or installs them itself.
- Reviewed third-party apps, grouped as Recommended, Recently updated, Media & Video, Tools & Utilities, File
  Management, Launchers, Browsers, Screensavers, Gaming & Streaming, Network & Connectivity and Open Source.
  Empty groups are hidden.
- Install and update with the D-pad, in English, French or Arabic (RTL)
- Shows whether each app fits this TV (Android version and 32/64-bit CPU) and offers only a matching APK
- Search covers only the signed catalog
- No ads, analytics, tracking or account

| | |
|---|---|
| ![Discover](docs/screenshots/en-discover.png) | ![App details](docs/screenshots/en-app-details.png) |
| ![Google Play app](docs/screenshots/en-play-page.png) | ![Search](docs/screenshots/en-search.png) |
| ![Arabic](docs/screenshots/ar-discover.png) | ![Arabic settings](docs/screenshots/ar-settings.png) |

## Install
1. Download `SecretoTVStore-<version>.apk` from the GitHub release and check it against `SHA256SUMS`.
2. Install it on the TV, for example with `adb install SecretoTVStore-<version>.apk`, or copy it with a file
   manager and open it.
3. Open Secreto TV Store. The first time you install an app, Android asks you to allow Secreto TV Store to install
   apps; allow it once.

Needs Android 6.0 (API 23) or newer. Google Play entries follow Google Play's own requirements.

## Security
- The app list is signed (ECDSA P-256). Debug builds trust only the test key; release builds only production keys.
  Expired, replayed, rolled-back or malformed lists are refused.
- Every APK is checked before installing: SHA-256 and size, package name, version, signing certificate,
  compatibility with the installed app, and no downgrade. Files that fail are deleted.
- Only apps from the verified list can be installed. There is no install-from-any-link, no arbitrary GitHub
  repository, no phone companion server, no root, accessibility or Shizuku.
- Google Play entries carry no download at all; the store only opens `market://details?id=<package>` in the Play
  Store app for a validated package name.
- Release builds refuse the debug key and refuse to build without a real signing key and production catalog key.
- Gradle dependencies are pinned in `gradle/verification-metadata.xml`.

Details: [SECURITY.md](SECURITY.md), [docs/SIGNING.md](docs/SIGNING.md), [docs/CATALOG.md](docs/CATALOG.md).
Privacy: [PRIVACY.md](PRIVACY.md).

## Build
Needs JDK 21 and the Android SDK (`sdk.dir=...` in `local.properties`).

```
./gradlew testDebugUnitTest lintDebug assembleDebug
python3 tools/test_catalog.py
```

`./gradlew assembleRelease` fails on purpose until the release signing and production catalog are configured.

## Languages
English (`values/`), French (`values-fr/`) and Arabic (`values-ar/`). Every new string needs all three
(`LocalizationTest` checks key parity). Catalog entries may carry French and Arabic text in `fr` and `ar` objects
(`note`, `desc`); brand names are not translated.

## Licence and credits
Secreto TV Store is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE).

It is based on [Open Shelf](https://github.com/wingedpanther/openshelf) by wingedpanther (GPL-3.0).
See [NOTICE.md](NOTICE.md) for the upstream baseline and what was changed, and
[THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for libraries.

The Geist font is licensed under the SIL Open Font License 1.1. See [FONT-LICENSE-OFL.txt](FONT-LICENSE-OFL.txt).

App names, descriptions and artwork in the catalog belong to their projects. The store links to each project's own
release files and does not redistribute them.
