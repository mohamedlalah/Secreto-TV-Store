# The Secreto TV Store catalog

The app installs **only** apps listed in a catalog it has verified. There is no crawler and no automatic inclusion:
every entry is added by hand after review.

## Files
| File | What |
|---|---|
| `catalog/<env>/source.json` | reviewed entries: id, name, collection, texts, art URLs and the official APK URLs |
| `catalog.json` | built by `tools/catalog.py build`; adds sha256, size, package, versionCode, certSha256, minSdk and ABI read from the real APKs |
| `catalog.sig` | `<keyId> <hex DER ECDSA P-256/SHA-256 signature over catalog.json>` |
| `version.json` | `{"generated": ...}`, lets the app skip downloads when nothing changed |
| `catalog/<env>/trusted-keys.txt` | `keyId=<hex DER SPKI>;...`, the public keys the app trusts |

## Format (`secreto-tv-store-catalog/1`)
```json
{ "format": "secreto-tv-store-catalog/1",
  "generated": "2026-12-06T20:44:58Z", "expires": "2027-01-05T20:44:58Z",
  "apps": [ { "id": "jellyfin-androidtv", "collection": "opensource", "package": "org.jellyfin.androidtv",
              "versionCode": 200199, "certSha256": "<64 hex>", "minSdk": 23,
              "apks": [ { "name": "...apk", "abi": "universal", "url": "https://github.com/...", "size": 29957341, "sha256": "<64 hex>" } ],
              "name": "...", "repo": "...", "room": "...", "note": "...", "maker": "...", "version": "...", "date": "...",
              "art": { "banner": "https://...", "icon": "https://..." } } ] }
```
`collection` is one of `official`, `recommended`, `opensource`. `abi` is one of `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`.

## What the app enforces
- The signature must verify with a trusted key id (debug: `test-dev-1`; release: production keys only).
- `format` must match and `generated`/`expires` must parse. An expired catalog, or one not strictly newer than the last
  accepted one, is refused (stale / replay / rollback).
- Every entry must pass `CatalogRules` (https URLs only, 64-hex sha256 and cert, known collection and ABI, size > 0);
  bad entries are dropped.
- Before install: streaming SHA-256 plus size, package, exact versionCode, signing cert (including the v3 rotation lineage),
  installed signer overlap and no downgrade. The bytes written to the PackageInstaller session are hashed again.
- Only APK variants that match the device's ABIs and Android version are offered; others are marked incompatible.

## Adding or updating an app
1. Use the developer's **official** release (GitHub Releases or the project's own site). No mirrors, repacks, pirated or modified apps.
2. Add or update the entry in `source.json` (only the official APK URL; never type hashes or certificates).
3. `python3 tools/catalog.py fetch source.json /tmp/apks && python3 tools/catalog.py build source.json /tmp/apks catalog.json`
4. Compare the package and certificate with the previous version. A changed certificate needs investigation.
5. Open a pull request; a second person reviews; the manual `Catalog` workflow signs and publishes.

Official SecretoTools apps are added only from their real releases. Nothing is guessed.

## Dev / test catalog
`catalog/dev/source.json` → `app/src/debug/assets/catalog.json`, signed with `catalog/dev/TEST-ONLY-catalog-key.pem`
(committed on purpose, **test only**). Release builds reject this key.

```sh
python3 tools/catalog.py fetch catalog/dev/source.json /tmp/apks
python3 tools/catalog.py build catalog/dev/source.json /tmp/apks app/src/debug/assets/catalog.json --days 90
python3 tools/catalog.py sign app/src/debug/assets/catalog.json catalog/dev/TEST-ONLY-catalog-key.pem test-dev-1
```

The dev catalog expires after 90 days; rebuild it to keep testing.

## Production key and rotation
- Generate offline: `openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out prod-1.pem`.
  Public key: `openssl ec -in prod-1.pem -pubout -outform DER | xxd -p | tr -d '\n'`.
- Keep the private key only in the protected `catalog` environment secret and an offline backup.
- **Rotation:** ship an app release that trusts both keys (`-Psecreto.catalogKeys=prod-1=...;prod-2=...`).
  Once most users have it, sign with `prod-2`; a later release drops `prod-1`.
- **Compromise:** ship a release that trusts only the new key. The `generated` anti-replay check keeps old catalogs out.
