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

## 2. APK release key
```sh
keytool -genkeypair -keystore ~/SecretoKeys/secreto-tv-store-release.jks -storetype PKCS12 \
  -alias secreto-tv-store -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=SecretoTools, O=SecretoTools"
# prompts for the keystore password (use a long random passphrase from your password manager)
keytool -list -v -keystore ~/SecretoKeys/secreto-tv-store-release.jks | grep "SHA256:"
```
Record the **SHA-256 certificate fingerprint** (public) — it goes into `docs/RELEASE_KEYS.md`, the store's own catalog
entry and `scripts/release.sh`.

`~/SecretoKeys/release-signing.properties` (chmod 600):
```properties
storeFile=/Users/<you>/SecretoKeys/secreto-tv-store-release.jks
storePassword=<from password manager>
keyAlias=secreto-tv-store
keyPassword=<same as storePassword for PKCS12>
```

## 3. Catalog key `prod-1`
```sh
openssl ecparam -name prime256v1 -genkey -noout | \
  openssl pkcs8 -topk8 -v2 aes-256-cbc -out ~/SecretoKeys/catalog-prod-1.pem   # prompts for a passphrase
chmod 600 ~/SecretoKeys/catalog-prod-1.pem
openssl ec -in ~/SecretoKeys/catalog-prod-1.pem -pubout -outform DER | xxd -p | tr -d '\n'   # public key (hex)
```
Put `prod-1=<hex>` in `catalog/production/trusted-keys.txt` (public, committed). `tools/catalog.py sign` asks for the
passphrase each time; the decrypted key is never written to disk.

## 4. Encrypted backups and recovery
```sh
hdiutil create -size 20m -fs APFS -encryption AES-256 -volname SecretoKeysBackup ~/SecretoKeysBackup.dmg
# copy secreto-tv-store-release.jks, catalog-prod-1.pem, release-signing.properties into the mounted volume
```
- Copy the `.dmg` to **two** offline media kept in different places (e.g. two USB drives). Store the disk-image password
  and the key passphrases in your password manager, plus a sealed paper copy.
- Recovery test (do it once now): mount a backup on another Mac, run `keytool -list` and
  `openssl ec -in catalog-prod-1.pem -noout` — both must ask for the passphrase and succeed.
- Compromise of the catalog key: ship an app release that trusts only `prod-2`; the anti-replay check keeps old
  catalogs out. Compromise of the APK key: publish a security notice immediately; Android cannot rotate it for
  already-installed copies without a v3 rotation — plan it with a new key and `apksigner rotate` before it is needed.

## 5. Build a signed release (local, never published by the script)
```sh
GRADLE_ARGS="-Psecreto.catalogKeys=prod-1=<hex> -Psecreto.catalogUrl=https://<owner>.github.io/Secreto-TV-Store/ \
  -Psecreto.projectUrl=https://github.com/<owner>/Secreto-TV-Store" \
  scripts/release.sh ~/SecretoKeys/release-signing.properties <APK cert SHA-256>
```
The script refuses a dirty tree, builds `assembleRelease` with dependency verification, checks the certificate and writes
`dist/SecretoTVStore-<version>.apk` with its SHA-256. Uploading it to GitHub Releases is a separate, manual owner step.

## Rules
- `.gitignore` blocks `*.jks`, `*.keystore`, `*.p12`, `*.pk8`, `*.pem` (except the TEST-ONLY dev key) and
  `*signing*.properties`.
- The release certificate SHA-256 goes into the store's own catalog entry, so self-updates are verified like every other app.
