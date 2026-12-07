# Production catalog

- `source.json`: reviewed entries (38 apps: 7 official, 31 third-party). `allowlist.json`: the only repositories and hosts
  the tool accepts.
- `art/`: artwork hosted by this repository's GitHub Pages site (currently the Remouse Multilingual icon, rendered from
  the app's own vector icon by `branding/Generate.java`).
- `trusted-keys.txt`: the production catalog public key, written by `scripts/make-production-keys.sh`.
- `catalog.json`, `catalog.sig`, `site/`: written and signed locally by `scripts/production-catalog.sh`. CI never signs.

Not present until the owner generates the production keys (docs/SIGNING.md).
