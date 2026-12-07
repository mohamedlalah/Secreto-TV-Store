# Release notes

## 1.0.0 (draft, not released)
Pending production keys, the production signed catalog, production device tests and owner approval.

### New
- **Official SecretoTools Apps** is the first row, with large tiles. 7 apps: 3 installed from GitHub releases
  (Secreto TV Launcher, Secreto TV Cleaner, Remouse Multilingual) and 4 opened in Google Play (SecretoTools TV,
  Secreto TV Shortcuts, Secreto Hub, Secreto TV Screen Test).
- **Google Play distribution type.** Play entries show a Google Play button (or Open when installed), with a QR code
  fallback when the Play Store app is missing. They never enter the download/install pipeline.
- **Reviewed catalog of 31 third-party apps** grouped as Recommended, Recently updated, Media & Video, Tools &
  Utilities, File Management, Launchers, Browsers, Screensavers, Gaming & Streaming, Network & Connectivity and Open
  Source. Empty rows are hidden; official apps are not repeated in category rows.
- Arabic names/descriptions in the catalog (`ar` object), used in the hero, rows, details and search.
- Owner CLI (`tools/catalog.py`): repository allowlist, continuity checks (package, certificate, versionCode),
  local signing, Play package checks, `site` output for GitHub Pages.

- **New visual identity:** TV-and-tiles icon with an eight-pointed star, Android TV banner, adaptive icons and a
  subtle Moroccan Zellige background across the app (docs/BRANDING.md).
- Account and subscription needs are stated in app descriptions (e.g. Mullvad is paid; Proton and Tailscale need an
  account; Home Assistant needs your server).

- **French** interface and French descriptions for all 38 catalog apps. Language options: Match TV, English,
  Français, العربية.
- **Warm ivory light theme** (`#F2EFE6` / `#FAF8F2`, deep green text, subtle sage Zellige pattern). The dark theme is
  unchanged.
- New installs start in Dark with the new **Emerald** accent; existing preferences are kept.
- **Splash:** dark emerald from the first frame (no white flash), Android 12+ system splash, then one centred icon,
  name and localized tagline. No artificial delay.

- **Smoother remote-control navigation** on Chromecast with Google TV: the Zellige wall is rendered once into a
  cached layer and focus moves no longer redraw or recompose the whole screen (janky frames 43% → 9%, GPU time per
  frame ~26 → ~13 ms in the optimized build; same look).
- **Self-update:** checked in the background at start (at most every 12 hours) and on demand in Settings → *Check for
  updates now*. The dialog shows the current and new version, download size and release notes; *Later* is
  remembered per version. Updates are verified like every app (SHA-256, size, package, versionCode, signing
  certificate) and installed through Android's own confirmation; settings are kept.

### Security
- The catalog rejects IPTV and stream-aggregator apps (app and `tools/catalog.py`). Media players and game streaming
  (Kodi, VLC, Jellyfin, Moonlight) are unaffected.
- Gradle dependency verification (SHA-256) and pinned Gradle distribution checksum.
- Release builds refuse the debug keystore.
- CI validates and verifies the signed catalog but never signs.

### Removed
- "Coming soon" card and the separate TV row.
- The "Hide IPTV and stream apps" setting; such apps are no longer accepted in the catalog at all.

### Known limitations
- Tested on Chromecast with Google TV (Android 14, 32-bit `armeabi-v7a`). 64-bit Android TV devices
  (`arm64-v8a`) were not tested on hardware. The APK ships the AndroidX graphics native library for all four ABIs
  (arm64-v8a, armeabi-v7a, x86, x86_64) and picks per-ABI APKs from the catalog for the device.
- Until Android compiles the app in the background (usually within a day of installing), the first sessions can be
  less smooth.
