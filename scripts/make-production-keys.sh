#!/bin/sh
# Generate the two independent production keys for Secreto TV Store, OUTSIDE the repository.
# Run it yourself in Terminal. Every password is typed at a hidden prompt by keytool/openssl;
# nothing secret is passed on a command line, written to a log or stored in this repository.
#
#   scripts/make-production-keys.sh            (keys go to ~/SecretoKeys)
#
# Prints only PUBLIC values: the APK certificate SHA-256 and the catalog public key, and writes
# catalog/production/trusted-keys.txt (public) for the release build.
set -eu
umask 077
# macOS without a system JDK: use the one bundled with Android Studio.
jbr="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if ! keytool -help >/dev/null 2>&1; then
    [ -x "$jbr/bin/keytool" ] || { echo "no Java keytool found (install a JDK or Android Studio)" >&2; exit 1; }
    PATH="$jbr/bin:$PATH"
fi
dir=${SECRETO_KEYS_DIR:-$HOME/SecretoKeys}
repo=$(cd "$(dirname "$0")/.." && pwd)
jks=$dir/secreto-tv-store-release.jks
pem=$dir/catalog-prod-1.pem

case "$dir/" in "$repo"/*) echo "refusing: $dir is inside the repository" >&2; exit 1;; esac
[ -e "$jks" ] || [ -e "$pem" ] && { echo "refusing: keys already exist in $dir (never overwrite a production key)" >&2; exit 1; }
mkdir -p -m 700 "$dir"

echo "== 1/2 APK release key (RSA 4096, PKCS12). keytool asks for a NEW keystore password twice."
keytool -genkeypair -keystore "$jks" -storetype PKCS12 -alias secreto-tv-store \
    -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=SecretoTools, O=SecretoTools"
chmod 600 "$jks"

echo "== 2/2 Catalog key prod-1 (ECDSA P-256, AES-256 encrypted). openssl asks for a NEW passphrase twice."
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -aes-256-cbc -out "$pem"
chmod 600 "$pem"

cat > "$dir/release-signing.properties" <<PROPS
# No passwords here: scripts/release.sh asks for them.
storeFile=$jks
keyAlias=secreto-tv-store
PROPS
chmod 600 "$dir/release-signing.properties"

echo "== Public fingerprints (enter the keystore password, then the catalog passphrase)"
cert=$(keytool -exportcert -rfc -keystore "$jks" -alias secreto-tv-store | openssl x509 -noout -fingerprint -sha256 | sed 's/.*=//; s/://g' | tr 'A-F' 'a-f')
pub=$(openssl pkey -in "$pem" -pubout -outform DER | xxd -p | tr -d '\n')
printf 'prod-1=%s\n' "$pub" > "$repo/catalog/production/trusted-keys.txt"
printf '%s\n' "$cert" > "$dir/apk-cert-sha256.txt"

echo
echo "APK certificate SHA-256:   $cert"
echo "Catalog public key prod-1: $(printf '%s' "$pub" | openssl dgst -sha256 | sed 's/.*= //') (SHA-256 of DER)"
echo "Wrote catalog/production/trusted-keys.txt (public) and $dir/apk-cert-sha256.txt"
echo "Next: make the encrypted backups (docs/SIGNING.md §4) before using the keys."
