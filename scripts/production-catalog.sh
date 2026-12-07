#!/bin/sh
# Build, sign and lay out the PRODUCTION catalog locally (owner only; CI never signs).
#   scripts/production-catalog.sh [--days N]
# Downloads every listed APK from its official URL, re-reads package/version/cert/sha256/size from the real files,
# applies the continuity checks against the previous production catalog, signs with catalog-prod-1.pem
# (openssl asks for the passphrase), verifies against catalog/production/trusted-keys.txt, then copies the result to
# app/src/release/assets/ (bundled in the release APK) and catalog/production/site/ (GitHub Pages).
set -eu
cd "$(dirname "$0")/.."
# macOS without a system JDK: apksigner (used by catalog.py) runs on Android Studio's bundled one.
jbr="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if ! /usr/libexec/java_home >/dev/null 2>&1 && [ -z "${JAVA_HOME:-}" ]; then export JAVA_HOME="$jbr" PATH="$jbr/bin:$PATH"; fi
key=${SECRETO_KEYS_DIR:-$HOME/SecretoKeys}/catalog-prod-1.pem
days=90; [ "${1:-}" = "--days" ] && days=$2
p=catalog/production
[ -f $p/trusted-keys.txt ] || { echo "no $p/trusted-keys.txt: run scripts/make-production-keys.sh first" >&2; exit 1; }
[ -f "$key" ] || { echo "catalog key not found: $key" >&2; exit 1; }

python3 -I tools/test_catalog.py
python3 -I tools/catalog.py fetch $p/source.json build/production-apks
prev=; [ -f $p/catalog.json ] && prev="--previous $p/catalog.json" && cp $p/catalog.json build/previous-catalog.json && prev="--previous build/previous-catalog.json"
python3 -I tools/catalog.py build $p/source.json build/production-apks $p/catalog.json --days "$days" $prev
python3 -I tools/catalog.py sign $p/catalog.json "$key" prod-1
python3 -I tools/catalog.py validate $p/catalog.json
python3 -I tools/catalog.py verify $p/catalog.json $p/trusted-keys.txt
mkdir -p app/src/release/assets
cp $p/catalog.json $p/catalog.sig app/src/release/assets/
python3 -I tools/catalog.py site $p/catalog.json $p/site
echo "Production catalog signed. Review 'git diff', commit, then push to publish it on GitHub Pages."
