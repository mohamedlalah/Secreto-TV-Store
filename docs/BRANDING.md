# Branding assets

The app currently ships vector placeholders that follow the existing design. Final assets replace them at the paths
below; the design itself does not change.

| Asset | Path | Size / format | Now |
|---|---|---|---|
| Launcher icon (legacy + Play-style) | `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png` (and `-xxhdpi` 144, `-xhdpi` 96, `-hdpi` 72, `-mdpi` 48) | 192×192 PNG at xxxhdpi, sRGB | vector `drawable/ic_launcher.xml` |
| Adaptive icon foreground | `app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png` (or a vector in `drawable/`) | 108×108 dp = 432×432 px PNG, transparent, artwork inside the central 72 dp (288 px) safe zone | in `ic_launcher.xml` |
| Adaptive icon background | `app/src/main/res/mipmap-xxxhdpi/ic_launcher_background.png` or a colour | 432×432 px PNG, opaque, or a single colour | `#0B2B28` |
| Adaptive icon XML | `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | `<adaptive-icon>` with the two layers (+ `<monochrome>` optional) | not present |
| TV banner | `app/src/main/res/drawable-xhdpi/banner.png` | 320×180 px PNG (xhdpi), opaque, app name legible at 1 m | vector `drawable/banner.xml` (320×180 dp) |
| Store/release icon | `docs/brand/icon-512.png` | 512×512 PNG, 32-bit | not present |
| In-app mark | `app/src/main/res/drawable/mark.xml`, `mark_dark.xml` | vector, 1:1 | present |
| GitHub social preview | `docs/brand/social-preview.png` (uploaded in repo Settings → Social preview) | 1280×640 PNG/JPG, < 1 MB, key content inside the central 1200×600 | not present |
| README hero (optional) | `docs/brand/readme-hero.png` | 1920×1080 or 1600×900 PNG | screenshots used |

When the PNG launcher icons are added, point `android:icon` in `AndroidManifest.xml` to `@mipmap/ic_launcher`, and
`android:banner` stays `@drawable/banner` (the PNG in `drawable-xhdpi` takes priority only if the XML is removed).

## Colours
| Use | Light | Dark |
|---|---|---|
| Brand teal (mark) | `#0F766E` | `#5EEAD4` |
| Brand deep (icon background) | `#0B2B28` | `#0B2B28` |
| Default accent, Sage | `#3F6F55` | `#7DB592` |
| Wall (background) | `#FAFAF8` | `#121211` |
| Ink (text) | `#1D1D1F` | `#F2F2EE` |

Other accents (user choice): Red `#C23B2E`/`#E8735F`, Ochre `#9A6412`/`#E0A84A`, Plum `#5B4B8A`/`#A597E0`.

Font: Geist (OFL 1.1), already bundled.
