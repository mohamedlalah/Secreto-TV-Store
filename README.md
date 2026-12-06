# Secreto TV Store

**Discover. Install. Update.**

An app store for Android TV and Google TV by SecretoTools. It installs a short, reviewed list of TV apps from their
developers' official releases, checks every file before installing it, and keeps the apps up to date.

> Status: **0.1.0-alpha, internal testing only.** Not released. Debug builds use a TEST-ONLY catalog.

## What it does
- Browse curated collections: **Official SecretoTools apps** (coming soon), **Recommended** and **Open source**
- Install and update apps with the D-pad, in English or Arabic (RTL)
- Shows whether each app fits this TV (Android version and 32/64-bit CPU) and offers only a matching APK
- No ads, analytics, tracking or account

## Security
- The app list is signed (ECDSA P-256). Debug builds trust only the test key; release builds only production keys.
  Expired, replayed or malformed lists are refused.
- Every APK is checked before installing: SHA-256 and size, package name, version, signing certificate,
  compatibility with the installed app, and no downgrade. Files that fail are deleted.
- Only apps from the verified list can be installed. There is no install-from-any-link, no phone companion server,
  no root, accessibility or Shizuku.
- Release builds refuse to run without a real signing key. See [docs/SIGNING.md](docs/SIGNING.md).

Catalog format, review rules and key rotation: [docs/CATALOG.md](docs/CATALOG.md).

## Build
Needs JDK 21 and the Android SDK (`sdk.dir=...` in `local.properties`).

```
./gradlew testDebugUnitTest lintDebug assembleDebug
```

`./gradlew assembleRelease` fails on purpose until the release signing and production catalog are configured.

## Languages
English (`values/`) and Arabic (`values-ar/`). Every new string needs both.

## Licence and credits
Secreto TV Store is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE).

It is based on [Open Shelf](https://github.com/wingedpanther/openshelf) by wingedpanther (GPL-3.0).
See [NOTICE.md](NOTICE.md) for the upstream baseline and what was changed.

The Geist font is licensed under the SIL Open Font License 1.1. See [FONT-LICENSE-OFL.txt](FONT-LICENSE-OFL.txt).

App names, descriptions and artwork in the catalog belong to their projects.
