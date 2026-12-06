# Signing Secreto TV Store

## Debug builds
`./gradlew assembleDebug` signs with the Android SDK debug key. Debug APKs are for internal testing only.
They trust only the TEST-ONLY catalog key in `catalog/dev/` and ship the dev catalog in `app/src/debug/assets/`.

## Release builds (S-02)
A release build **refuses to run** unless all of the following are present. There is no fallback to the debug key.

| Gradle property / file | What |
|---|---|
| `-Psecreto.signing=/secure/path/release-signing.properties` | properties file **outside the repository** with `storeFile`, `storePassword`, `keyAlias`, `keyPassword` |
| `-Psecreto.catalogKeys=prod-1=<hex DER SubjectPublicKeyInfo>[;prod-2=...]` | production catalog public key(s); test keys (ids `test*` or the dev key) are rejected |
| `-Psecreto.catalogUrl=https://.../` | where the signed catalog is hosted (https only) |
| `-Psecreto.projectUrl=https://github.com/<owner>/Secreto-TV-Store` | optional, enables "Report a problem" |
| `app/src/release/assets/catalog.json` + `catalog.sig` | production-signed bundled catalog |

The `checkReleaseConfig` task runs before every release build and lists what is missing.

Example `release-signing.properties` (keep it, and the keystore, outside the repo):

```properties
storeFile=/secure/keys/secreto-tv-store-release.jks
storePassword=...
keyAlias=secreto-tv-store
keyPassword=...
```

Build and check locally (never tags, pushes or publishes):

```sh
GRADLE_ARGS="-Psecreto.catalogKeys=... -Psecreto.catalogUrl=https://... -Psecreto.projectUrl=https://..." \
  scripts/release.sh /secure/keys/release-signing.properties <expected-cert-sha256>
```

## Rules
- Never commit keystores, `.properties` files with passwords, or private keys. `.gitignore` blocks `*.jks`, `*.keystore`,
  `*.p12`, `*.pk8`, `*.pem` (except the TEST-ONLY dev key) and `*signing*.properties`.
- The owner generates the production keystore offline, once. Losing it means users must uninstall to update; keep two backups.
- The release certificate SHA-256 goes into the app's own catalog entry, so self-updates are verified like every other app.
- No production key has been generated yet.
