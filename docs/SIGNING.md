# Signing Secreto TV Store

Two independent production keys, both generated and kept **offline on the owner's trusted Mac**:

| Key | Signs | Algorithm | Never |
|---|---|---|---|
| APK release key | `SecretoTVStore-<version>.apk` (GitHub Releases) | RSA 4096, keystore `.jks` | in the repo, in GitHub Secrets, in CI |
| Catalog key `prod-1` | `catalog.json` → `catalog.sig` (GitHub Pages) | ECDSA P-256, encrypted PKCS#8 | in the repo, in GitHub Secrets, in CI |

Losing the APK key means every user must uninstall to get updates. Losing the catalog key means an app update that trusts a
new key. Keep two encrypted backups of each.

> **Status: prepared, not done.** No production key has been generated. Steps 1–3 need the owner's explicit approval.

## Debug builds
`./gradlew assembleDebug` signs with the Android SDK debug key, trusts only the TEST-ONLY catalog key in `catalog/dev/`
and ships the dev catalog in `app/src/debug/assets/`. Debug APKs are for internal testing only.

## What a release build refuses (`checkReleaseConfig`)
- no `-Psecreto.signing=<properties outside the repo>`, a missing field, a keystore inside the repository,
  **the Android debug keystore or the `androiddebugkey` alias**;
- no `-Psecreto.catalogKeys`, or any key whose id starts with `test` or equals the dev key;
- no `https://` `-Psecreto.catalogUrl`;
- no production-signed `app/src/release/assets/catalog.json` + `catalog.sig`.

`scripts/release.sh` additionally checks the built APK's certificate against the expected SHA-256.

## 1. Prepare a private folder (owner, once)
```sh
mkdir -m 700 ~/SecretoKeys        # outside every repository; FileVault on
cd ~/SecretoKeys
```
Use the macOS Terminal directly (not a recorded session). Passwords are typed at prompts only — never put them in a
command line, a file in the repo, or shell history.

## 2–3. Generate both keys (one script, owner only)
```sh
scripts/make-production-keys.sh
```
It refuses to run inside the repository or to overwrite an existing key, then:
- creates the **APK key** `~/SecretoKeys/secreto-tv-store-release.jks` (PKCS12, RSA 4096, alias `secreto-tv-store`);
  `keytool` asks for the new password at a hidden prompt;
- creates the **catalog key** `~/SecretoKeys/catalog-prod-1.pem` (ECDSA P-256, PKCS#8 encrypted with AES-256);
  `openssl` asks for the new passphrase at a hidden prompt;
- writes `~/SecretoKeys/release-signing.properties` with the keystore path and alias only (no passwords);
- prints the public **APK certificate SHA-256** and the **catalog public key** fingerprint, and writes
  `catalog/production/trusted-keys.txt` (`prod-1=<hex DER public key>`, public, committed).

Use two different passwords and keep both in your password manager.

## 4. Encrypted backups and recovery
```sh
hdiutil create -size 20m -fs APFS -encryption AES-256 -volname SecretoKeysBackup ~/SecretoKeysBackup.dmg
# copy secreto-tv-store-release.jks, catalog-prod-1.pem, release-signing.properties, apk-cert-sha256.txt into it
```
- Copy the `.dmg` to **two** offline media kept in different places (e.g. two USB drives). Store the disk-image password
  and the key passphrases in your password manager, plus a sealed paper copy.
- Recovery test (do it once now): mount a backup on another Mac, run `keytool -list` and
  `openssl ec -in catalog-prod-1.pem -noout` — both must ask for the passphrase and succeed.
- Compromise of the catalog key: ship an app release that trusts only `prod-2`; the anti-replay check keeps old
  catalogs out. Compromise of the APK key: publish a security notice immediately; Android cannot rotate it for
  already-installed copies without a v3 rotation — plan it with a new key and `apksigner rotate` before it is needed.

## 5. Production catalog and signed release (local, never published by the scripts)
```sh
scripts/production-catalog.sh                     # fetch APKs, rebuild, sign (passphrase prompt), verify, lay out site/
git commit -am "Production catalog" && \
scripts/release.sh ~/SecretoKeys/release-signing.properties "$(cat ~/SecretoKeys/apk-cert-sha256.txt)"
```
`release.sh` refuses a dirty tree, asks for the keystore password at a hidden prompt (passed to Gradle only through its
environment), builds `assembleRelease` with dependency verification, the production catalog key and
`CATALOG_URL=https://<owner>.github.io/Secreto-TV-Store/`, checks the certificate and writes
`dist/SecretoTVStore-<version>.apk` with its SHA-256. Uploading it to GitHub Releases is a separate, manual owner step.

## 6. Self-update test (before the public release, controlled staging)
Test builds use the **production APK key** and versionCodes **below 100**, so the real 1.0.0 (100) later updates over them.
They read a short-lived staging catalog at `…/Secreto-TV-Store/staging/`, which production apps never fetch.
```sh
STAGING=https://mohamedlalah.github.io/Secreto-TV-Store/staging/
GRADLE_ARGS="-Psecreto.versionCode=90 -Psecreto.versionName=0.9.0-test -Psecreto.catalogUrl=$STAGING" scripts/release.sh …
GRADLE_ARGS="-Psecreto.versionCode=91 -Psecreto.versionName=0.9.1-test -Psecreto.catalogUrl=$STAGING" scripts/release.sh …
```
1. Install 0.9.0-test on the test TV (uninstall the debug build first, with the owner's approval: the signatures differ).
2. Upload 0.9.1-test to a GitHub **pre-release**; add the store's own entry (package `com.secreto.tvstore`, the release
   certificate, that asset's URL/size/SHA-256) to a copy of the production catalog, sign it with `prod-1` and
   `--days 1`, and publish it under `catalog/production/site/staging/`.
3. In 0.9.0-test: Settings → *Check for updates now* → the localized dialog shows both versions, size and notes →
   *Update* → Android's own confirmation → 0.9.1-test runs with the user's settings kept. *Later* must not prompt again
   for the same version. Then also check rejection of a tampered, expired and replayed staging catalog.
4. Delete the staging folder and the pre-release. Uninstall the test build before installing the final 1.0.0 only if
   needed (it is not: 100 > 91, same key).

## 7. Self-update entry after each public release
The store's own entry cannot be in the catalog bundled inside the same APK (its SHA-256 is not known yet). After the
GitHub release `vX.Y.Z` is published: `python3 -I tools/catalog.py propose mohamedlalah/Secreto-TV-Store vX.Y.Z`, add (with `"collection": "official"`)
the reviewed entry to `catalog/production/source.json`, run `scripts/production-catalog.sh`, commit and push. The app
never lists this entry; it only drives the update prompt.

## Rules
- `.gitignore` blocks `*.jks`, `*.keystore`, `*.p12`, `*.pk8`, `*.pem` (except the TEST-ONLY dev key) and
  `*signing*.properties`.
- The release certificate SHA-256 goes into the store's own catalog entry, so self-updates are verified like every other app.
