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

# macOS without a system JDK: use the one bundled with Android Studio.
jbr="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if [ -z "${JAVA_HOME:-}" ] && ! /usr/libexec/java_home >/dev/null 2>&1; then export JAVA_HOME="$jbr"; fi
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)}
sdk=${sdk:-$HOME/Library/Android/sdk}
export ANDROID_HOME="$sdk"
apksigner=$(ls "$sdk"/build-tools/*/apksigner | sort -V | tail -1)
aapt2=$(ls "$sdk"/build-tools/*/aapt2 | sort -V | tail -1)

[ -z "$(git status --porcelain)" ] || { echo "working tree has changes" >&2; exit 1; }

keys=$(cat catalog/production/trusted-keys.txt)
owner=${SECRETO_OWNER:-mohamedlalah}
defaults="-Psecreto.catalogKeys=$keys -Psecreto.catalogUrl=https://$owner.github.io/Secreto-TV-Store/ -Psecreto.projectUrl=https://github.com/$owner/Secreto-TV-Store"

# The keystore password is read at a hidden prompt and handed to Gradle only through its environment.
printf 'Keystore password: ' >&2; stty -echo; read -r SECRETO_STORE_PASSWORD; stty echo; echo >&2
export SECRETO_STORE_PASSWORD
./gradlew --no-daemon -q -Psecreto.signing="$props" $defaults ${GRADLE_ARGS:-} assembleRelease
unset SECRETO_STORE_PASSWORD
apk=app/build/outputs/apk/release/app-release.apk

"$apksigner" verify --print-certs "$apk" | grep -qi "SHA-256 digest: $cert" || { echo "APK is not signed with the expected release key" >&2; exit 1; }

# Name the file after the version actually built (GRADLE_ARGS may override it for the self-update test).
version=$("$aapt2" dump badging "$apk" | sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p")
code=$("$aapt2" dump badging "$apk" | sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p")
[ -n "$version" ] && [ -n "$code" ] || { echo "cannot read the built APK's version" >&2; exit 1; }
echo "Built com.secreto.tvstore $version (versionCode $code)"
mkdir -p dist
cp "$apk" "dist/SecretoTVStore-$version.apk"
shasum -a 256 "dist/SecretoTVStore-$version.apk"
echo "Built dist/SecretoTVStore-$version.apk. Not published."
