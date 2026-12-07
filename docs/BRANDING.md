# Branding

Original identity for Secreto TV Store by SecretoTools: a TV with a grid of app tiles, one tile an eight-pointed star,
over a subtle Moroccan Zellige-inspired lattice (eight-pointed stars joined by straight bands). All geometry is drawn in
code; no external images or fonts beyond the bundled Geist (OFL 1.1).

## Source and regeneration
- Master generator: `branding/Generate.java` (JDK only, no extra libraries)
- Editable vector masters: `branding/svg/*.svg` (written by the generator)

```sh
java branding/Generate.java      # from the repository root; rewrites every asset below
```

## Assets
| Asset | Path | Size / format |
|---|---|---|
| App icon (release, legacy) | `branding/png/icon-512.png` | 512×512 PNG |
| Adaptive foreground | `branding/png/adaptive-foreground-432.png` | 432×432 PNG, transparent, symbol inside the 66 dp safe zone |
| Adaptive background | `branding/png/adaptive-background-432.png` | 432×432 PNG, opaque |
| Launcher icons | `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`, `ic_launcher_round.png` | 48/72/96/144/192 px |
| Adaptive layers | `app/src/main/res/mipmap-*/ic_launcher_foreground.png`, `ic_launcher_background.png` | 108/162/216/324/432 px |
| Adaptive icon | `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml` | API 26+ |
| Android TV banner | `app/src/main/res/drawable-xhdpi/banner.png` (+ `drawable-xxxhdpi/banner.png` 640×360) | 320×180 PNG, 16:9 |
| Banner master | `branding/png/tv-banner-320x180.png` | 320×180 PNG |
| In-app mark | `app/src/main/res/drawable/mark.xml`, `mark_dark.xml` | VectorDrawable |
| In-app Zellige wall | `app/src/main/res/drawable-nodpi/zellige_tile.png` | 160×160 PNG tile, white on transparent, tinted in code |
| GitHub social preview | `branding/png/social-preview-1280x640.png` | 1280×640 PNG (upload in repo Settings → Social preview) |
| Splash icon | `app/src/main/res/drawable-xhdpi/splash_icon.png` (224 px), `drawable-xxxhdpi/splash_icon.png` (448 px) | 112 dp, used by `drawable/splash_window.xml` |
| Review sheet | `branding/preview-sheet.png` | all assets together |

The manifest uses `@mipmap/ic_launcher`, `@mipmap/ic_launcher_round` and `@drawable/banner`.

## In-app background
`ZelligeWall()` (Ui.kt) draws the tile once through a repeating bitmap shader in its own graphics layer, behind all
screens. Dark theme: mint `#5EEAD4` lines at 7% over a soft `#0B2B28` top glow; light theme: sage `#8CA89B` lines at
16% on warm ivory. Cards, text and focus rings sit on their own opaque surfaces above it. No animation, blur or per-frame allocation.
New installs start in the Dark appearance with the Emerald accent; existing installs keep their saved choices.

## Splash
The window theme (`Theme.SecretoTvStore`, `values/themes.xml` and `values-v31/themes.xml`) paints dark emerald
`#0B2B28` from the first frame, so there is no white flash. On Android 12+ the system splash uses the same colour and
the launcher icon. While the catalog loads, the app shows one centred composition on the Zellige wall: icon, name and
the localized tagline (EN "Discover. Install. Update.", FR "Découvrez. Installez. Mettez à jour.", AR "اكتشف. ثبّت.
حدّث."). There is no artificial delay. Debug builds can show it for screenshots with
`adb shell am start -n com.secreto.tvstore/.MainActivity --ez preview_splash true` (after a force-stop).

## Light theme (warm ivory)
| Role | Value |
|---|---|
| Background | `#F2EFE6` |
| Cards / surfaces | `#FAF8F2` |
| Primary text | `#173B32` |
| Secondary text | `#52635B` |
| Pattern | `#8CA89B` at 16% |
| Accent (Emerald) | `#0F766E` |

## Colours
| Role | Value |
|---|---|
| Dark emerald (backgrounds) | `#0B2B28` |
| Primary teal | `#0F766E` |
| Mint accent | `#5EEAD4` |
| Sage (default UI accent) | `#3F6F55` / dark `#7DB592` |
| Off-white text | `#F5F5F0` |

Emerald accent (default for new installs): `#0F766E` / dark `#5EEAD4`. Other user accents: Red `#C23B2E`/`#E8735F`, Ochre `#9A6412`/`#E0A84A`, Plum `#5B4B8A`/`#A597E0`.

## Catalog artwork hosted here
`catalog/production/art/remouse-multilingual.png`: the Remouse Multilingual icon, rendered from the app's own vector
(`ic_launcher.xml` in mohamedlalah/remouse) on a dark tile, because the release has no published artwork.
