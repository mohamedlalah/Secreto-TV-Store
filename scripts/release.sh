#!/bin/sh
# Build and check a signed release APK locally. It never tags, pushes or publishes:
# publishing a release needs the owner's explicit approval and is done by hand.
#
# usage: scripts/release.sh <signing.properties outside the repo> <expected release cert SHA-256>
#   with -Psecreto.catalogKeys / catalogUrl / projectUrl in GRADLE_ARGS (see docs/SIGNING.md)
set -eu

if [ $# -ne 2 ] || [ ! -f "$1" ]; then
    echo "usage: scripts/release.sh <signing.properties> <expected-cert-sha256>" >&2
    exit 2
fi
props=$1
cert=$(printf '%s' "$2" | tr 'A-F' 'a-f' | tr -d ':')
cd "$(dirname "$0")/.."

version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties)}
apksigner=$(ls "$sdk"/build-tools/*/apksigner | sort -V | tail -1)

[ -z "$(git status --porcelain)" ] || { echo "working tree has changes" >&2; exit 1; }

./gradlew --no-daemon -q -Psecreto.signing="$props" ${GRADLE_ARGS:-} assembleRelease
apk=app/build/outputs/apk/release/app-release.apk

"$apksigner" verify --print-certs "$apk" | grep -qi "SHA-256 digest: $cert" || { echo "APK is not signed with the expected release key" >&2; exit 1; }

mkdir -p dist
cp "$apk" "dist/SecretoTVStore-$version.apk"
shasum -a 256 "dist/SecretoTVStore-$version.apk"
echo "Built dist/SecretoTVStore-$version.apk. Not published."
