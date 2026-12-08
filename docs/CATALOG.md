# The Secreto TV Store catalog

The app installs **only** apps listed in a catalog it has verified. There is no crawler, no GitHub search and no automatic
inclusion: every entry is reviewed by the owner, and the owner signs the catalog locally.

## Files
| File | What |
|---|---|
| `catalog/production/allowlist.json` | the only repositories, official download hosts and Google Play packages entries may use |
| `catalog/production/source.json` | reviewed entries: texts (EN + AR), collection, room, art and official APK URLs |
| `catalog/production/site/` | the signed output published on GitHub Pages: `catalog.json`, `catalog.sig`, `version.json` |
| `catalog/production/trusted-keys.txt` | `keyId=<hex DER SPKI>;...`, the public catalog keys release builds trust |
| `catalog/dev/` | same layout, signed with the TEST-ONLY key for debug builds |

## Format (`secreto-tv-store-catalog/1`)
```json
{ "format": "secreto-tv-store-catalog/1", "generated": "2026-12-07T20:00:00Z", "expires": "2027-01-06T20:00:00Z",
  "apps": [
   { "id": "jellyfin-androidtv", "distribution": "GITHUB_APK", "collection": "opensource", "room": "Video",
     "package": "org.jellyfin.androidtv", "versionCode": 200199, "certSha256": "<64 hex>", "minSdk": 23,
     "apks": [ { "name": "...apk", "abi": "universal", "url": "https://github.com/...", "size": 29957341, "sha256": "<64 hex>" } ],
     "name": "...", "repo": "owner/name", "note": "...", "desc": "...", "ar": { "note": "...", "desc": "..." },
     "maker": "...", "licence": "...", "version": "...", "date": "...", "art": { "icon": "https://...", "banner": "https://..." } },
   { "id": "secreto-tv-shortcuts", "distribution": "GOOGLE_PLAY", "collection": "official", "room": "Tools",
     "package": "com.secreto.tvshortcuts", "name": "...", "note": "...", "ar": { "note": "..." }, "maker": "SecretoTools",
     "apks": [], "art": { "icon": "https://..." } } ] }
```
- `distribution`: `GITHUB_APK` (verified APK download, the default) or `GOOGLE_PLAY` (listing only). Anything else is refused.
- `GOOGLE_PLAY` entries carry **no** APK, URL, hash or certificate. The app builds `market://details?id=<package>` from the
  validated package name and sends it only to the Play Store app (`com.android.vending`); if Play is missing it shows a QR
  code of `https://play.google.com/store/apps/details?id=<package>`. They never enter the download/install pipeline.
- `collection`: `official` (SecretoTools, always first), `recommended`, `opensource`.
- `room` decides the Discover shelf: Media & Video, Tools & Utilities, File Management, Launchers, Browsers, Screensavers,
  Gaming & Streaming, Network & Connectivity. Empty shelves are hidden.
- `abi`: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`.

## What the app enforces
- Signature by a trusted key id (debug: `test-dev-1`; release: production keys only), matching `format`, parseable
  `generated`/`expires`. A downloaded catalog must be unexpired and strictly newer than the one in use (stale / replay /
  rollback). On network errors the last verified catalog stays in use.
- Every entry passes `CatalogRules`; bad entries are dropped.
- Before install: streaming SHA-256 plus size, package, exact versionCode, signing cert (with v3 rotation lineage),
  installed-signer overlap, no downgrade, ABI and Android version. The bytes written to the PackageInstaller session are
  hashed again. Android's own confirmation is always shown for new installs and for the store's own update; on Android 12+
  updates of apps the store itself installed may skip it (`USER_ACTION_NOT_REQUIRED`).

## Owner workflow (no app code changes)
All commands run on the owner's Mac from the repository root; `P=catalog/production`.

**Check for new releases** (reports only):
```sh
python3 -I tools/catalog.py check $P/source.json
```
**Approve an update** of an allowlisted app:
```sh
python3 -I tools/catalog.py bump $P/source.json jellyfin-androidtv v0.20.2
```
**Add an app**: add its repository (and official download host, if not GitHub) to `$P/allowlist.json` after review, then
```sh
python3 -I tools/catalog.py propose $P/source.json owner/repo        # prints a draft entry; fill the TODOs, add EN+AR text
```
**Add a Google Play app** (official SecretoTools apps only): add the package to `allowlist.json` → `"play"`, check it is public
with `python3 -I tools/catalog.py play <package>`, and add an entry with `"distribution": "GOOGLE_PLAY"`.

**Remove a withdrawn or unsafe app**: delete its entry from `source.json` (the next signed catalog no longer offers it).

**Build, verify, sign, publish**:
```sh
python3 -I tools/catalog.py fetch $P/source.json ~/SecretoCatalogAPKs
python3 -I tools/catalog.py build $P/source.json ~/SecretoCatalogAPKs /tmp/catalog.json --days 30 --previous $P/site/catalog.json
python3 -I tools/catalog.py sign /tmp/catalog.json ~/SecretoKeys/catalog-prod-1.pem prod-1     # asks for the passphrase
python3 -I tools/catalog.py verify /tmp/catalog.json $P/trusted-keys.txt
python3 -I tools/catalog.py site /tmp/catalog.json $P/site
git add $P && git commit -m "Catalog: ..." && git push      # the Catalog workflow re-verifies and deploys to Pages
```
`build` reads package, versionCode, certificate, minSdk, ABIs, size and SHA-256 from the real APKs, refuses anything not in
the allowlist, and with `--previous` refuses a changed package, a changed signing certificate or a lower versionCode.
A legitimate certificate rotation needs `--allow-cert-change <id>` after confirming it with the developer.

Re-sign at least every 30 days (catalogs expire). The app keeps using its last verified catalog meanwhile, but will not
accept an expired one as an update.

## Dev / test catalog
```sh
python3 -I tools/catalog.py build catalog/dev/source.json <apks> app/src/debug/assets/catalog.json --days 90
python3 -I tools/catalog.py sign app/src/debug/assets/catalog.json catalog/dev/TEST-ONLY-catalog-key.pem test-dev-1
```

## Catalog key rotation
Ship an app release that trusts both keys (`-Psecreto.catalogKeys=prod-1=...;prod-2=...`), switch signing to `prod-2`,
later drop `prod-1`. Compromise: ship a release trusting only the new key.
