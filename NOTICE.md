# NOTICE

Secreto TV Store is a modified version of **Open Shelf** by wingedpanther,
<https://github.com/wingedpanther/openshelf>, licensed under the GNU General Public License v3.0.
Secreto TV Store is distributed under the same licence (see `LICENSE`). Upstream copyright notices are kept.

- Upstream baseline: `651365702068927bfc7732f9e7548481050c27f6` (tag `upstream-baseline-6513657`), commit "Add myDV to the catalog's manual include list".
- Upstream git history is preserved in this repository.
- Modified by SecretoTools. Changes made 2026-12-06 (Phase 2 MVP).
- The Geist font is © The Geist Project Authors, SIL Open Font License 1.1 (`FONT-LICENSE-OFL.txt`), unchanged.
- App names, icons and artwork shown in the catalog belong to their developers.

## Summary of changes
- New identity: name, `com.secreto.tvstore`, temporary neutral icon/banner; English and Arabic only.
- Security: full APK verification before install (S-01); release builds refuse missing or invalid signing (S-02);
  independent signed catalog with freshness and anti-replay checks.
- Removed: HTTP phone companion server, install from arbitrary GitHub repos, manual links, GitHub token, per-app
  signing-key override, weekly crawler, VirusTotal scanning workflow, Discord, website and upstream update endpoints.
- Added: curated collections, compatibility and integrity indicators, Privacy and Licences screens, catalog tooling and docs.

## Files changed since the baseline (2026-12-06)
The exact diff: `git diff upstream-baseline-6513657 HEAD`.

| Change | File |
|---|---|
| removed | `.github/FUNDING.yml` |
| modified | `.github/ISSUE_TEMPLATE/bug.yml` |
| removed | `.github/ISSUE_TEMPLATE/config.yml` |
| modified | `.github/ISSUE_TEMPLATE/feature.yml` |
| removed | `.github/ISSUE_TEMPLATE/missing-app.yml` |
| modified | `.github/workflows/build.yml` |
| modified | `.github/workflows/catalog.yml` |
| removed | `.github/workflows/virustotal.yml` |
| modified | `.gitignore` |
| modified | `README.md` |
| modified | `app/build.gradle.kts` |
| added | `app/src/debug/assets/catalog.json` |
| added | `app/src/debug/assets/catalog.sig` |
| modified | `app/src/main/AndroidManifest.xml` |
| removed | `app/src/main/assets/catalog.json` |
| removed | `app/src/main/assets/companion.html` |
| added | `app/src/main/java/com/secreto/tvstore/Config.kt` |
| added | `app/src/main/java/com/secreto/tvstore/Trust.kt` |
| removed | `app/src/main/java/io/github/wingedpanther/openshelf/Companion.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Data.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Data.kt` |
| removed | `app/src/main/java/io/github/wingedpanther/openshelf/Direct.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/HomeRow.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/HomeRow.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Installer.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Installer.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Lock.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Lock.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/MainActivity.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/MainActivity.kt` |
| removed | `app/src/main/java/io/github/wingedpanther/openshelf/ManualLinks.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Screens.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Screens.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Tls.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Tls.kt` |
| moved and modified | `app/src/main/java/com/secreto/tvstore/Ui.kt` ← `app/src/main/java/io/github/wingedpanther/openshelf/Ui.kt` |
| removed | `app/src/main/res/drawable-nodpi/mark.png` |
| removed | `app/src/main/res/drawable-nodpi/mark_dark.png` |
| removed | `app/src/main/res/drawable-xhdpi/banner.png` |
| added | `app/src/main/res/drawable/banner.xml` |
| removed | `app/src/main/res/drawable/discord_qr.xml` |
| added | `app/src/main/res/drawable/ic_launcher.xml` |
| added | `app/src/main/res/drawable/mark.xml` |
| added | `app/src/main/res/drawable/mark_dark.xml` |
| removed | `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png` |
| modified | `app/src/main/res/values-ar/strings.xml` |
| removed | `app/src/main/res/values-de/strings.xml` |
| removed | `app/src/main/res/values-es/strings.xml` |
| removed | `app/src/main/res/values-ja/strings.xml` |
| removed | `app/src/main/res/values-zh-rCN/strings.xml` |
| removed | `app/src/main/res/values-zh-rTW/strings.xml` |
| modified | `app/src/main/res/values/strings.xml` |
| added | `app/src/test/java/com/secreto/tvstore/ApkVerifyTest.kt` |
| added | `app/src/test/java/com/secreto/tvstore/CatalogRulesTest.kt` |
| added | `app/src/test/java/com/secreto/tvstore/CatalogTrustTest.kt` |
| added | `app/src/test/java/com/secreto/tvstore/DisabledFeaturesTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/AbiTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/AbiTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/CatalogParseTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/CatalogParseTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/CatalogSignatureTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/CatalogSignatureTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/DownloadTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/DownloadTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/GitHubCacheTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/GitHubCacheTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/KeyStatusTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/KeyStatusTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/ListedAsTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/ListedAsTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/NewsTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/NewsTest.kt` |
| removed | `app/src/test/java/io/github/wingedpanther/openshelf/RepoParseTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/SignatureRulesTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/SignatureRulesTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/SortTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/SortTest.kt` |
| moved and modified | `app/src/test/java/com/secreto/tvstore/VersionTest.kt` ← `app/src/test/java/io/github/wingedpanther/openshelf/VersionTest.kt` |
| removed | `art/mark.svg` |
| added | `catalog/dev/TEST-ONLY-catalog-key.pem` |
| added | `catalog/dev/source.json` |
| added | `catalog/dev/trusted-keys.txt` |
| added | `catalog/production/README.md` |
| added | `docs/CATALOG.md` |
| added | `docs/SIGNING.md` |
| removed | `docs/demo.gif` |
| removed | `docs/demo.mp4` |
| removed | `docs/screenshots/01-discover.png` |
| removed | `docs/screenshots/02-categories.png` |
| removed | `docs/screenshots/03-category-page.png` |
| removed | `docs/screenshots/04-app-page.png` |
| removed | `docs/screenshots/05-search.png` |
| removed | `docs/screenshots/07-settings.png` |
| modified | `scripts/release.sh` |
| modified | `settings.gradle.kts` |
| removed | `tools/announce.py` |
| added | `tools/catalog.py` |
| removed | `tools/crawl.py` |
| removed | `tools/overrides.json` |
| removed | `tools/publish.py` |
| removed | `tools/scan.py` |
| removed | `tools/site/app.js` |
| removed | `tools/site/help.html` |
| removed | `tools/site/index.html` |
| removed | `tools/site/style.css` |
