# Security policy

## Reporting a vulnerability
Please report security problems privately through GitHub's **Report a vulnerability** (Security → Advisories) on
this repository. Do not open a public issue. Include the version, device and steps to reproduce.

Supported: the latest release only.

## Trust model
- **Catalog:** `catalog.json` is signed with an offline ECDSA P-256 key (`catalog.sig`). The app embeds the trusted
  public keys; release builds contain only production keys, debug builds only the test key. The app refuses
  expired catalogs, catalogs older than the one it already has (anti-replay / anti-rollback) and malformed entries.
- **APKs (GitHub/official mirrors):** before install the app checks SHA-256 and size, package name, versionCode,
  signing certificate (pinned per app), compatibility with the installed copy, and refuses downgrades.
  Downloads come only from hosts allowed for that app.
- **Google Play entries:** carry no APK, no hash and no download URL. The app validates the package name and opens
  only `market://details?id=<package>` with the Play Store package set explicitly. The APK pipeline rejects them.
- **Catalog maintenance:** `tools/catalog.py` builds the catalog only from repositories in `allowlist.json`, refuses
  package changes, certificate changes (unless explicitly allowed) and version downgrades, and signs locally.
  CI never holds the catalog key; it only validates and verifies the committed signed catalog.
- **Build:** dependencies are pinned by SHA-256 in `gradle/verification-metadata.xml`; the Gradle distribution is
  pinned by `distributionSha256Sum`. Release builds refuse the debug keystore.

Key handling, backups and rotation: [docs/SIGNING.md](docs/SIGNING.md), [docs/CATALOG.md](docs/CATALOG.md).

## Out of scope
The security of the third-party apps themselves. Each is reviewed before listing (official source, signing
certificate, permissions, TV usability), but they are maintained by their own developers.
