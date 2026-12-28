#!/usr/bin/env bash
# Prepares the signing of the release APK: makes the key `aiyustore` in the shared keystore if it is not there yet,
# writes keystore.properties (not in Git) and sets the four secrets on GitHub. Asks for the password of the keystore.
# Usage: android/signing.sh [keystore]
set -euo pipefail
cd "$(dirname "$0")"
keystore=$(realpath "${1:-$HOME/Keys/aiyu-soft-android-keys.jsk}")
alias=aiyustore
[ -f "$keystore" ] || { echo "No keystore at $keystore"; exit 1; }
read -rsp "Password of $keystore: " KEYSTORE_PASSWORD; echo
export KEYSTORE_PASSWORD
keytool -list -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD > /dev/null || { echo "The password does not open the keystore"; exit 1; }
if ! keytool -list -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD -alias "$alias" > /dev/null 2>&1; then
  cp -np "$keystore" "$keystore.bak-before-$alias"
  keytool -genkeypair -storetype PKCS12 -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD -keypass:env KEYSTORE_PASSWORD \
    -alias "$alias" -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Ayaan, OU=Aiyu Store, O=aiyu-ayaan"
  echo "Made the key $alias. Back up $keystore: without it no update of the app can be installed."
fi
(umask 077; printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' "$keystore" "$KEYSTORE_PASSWORD" "$alias" "$KEYSTORE_PASSWORD" > keystore.properties)
# GitHub gets this one key only: the shared keystore is too large for a secret, and its other keys belong to other apps.
only=$(mktemp -d); trap 'rm -rf "$only"' EXIT
keytool -importkeystore -srckeystore "$keystore" -srcstorepass:env KEYSTORE_PASSWORD -srcalias "$alias" \
  -destkeystore "$only/release.p12" -deststoretype PKCS12 -deststorepass:env KEYSTORE_PASSWORD > /dev/null 2>&1
base64 -w0 "$only/release.p12" | gh secret set ANDROID_KEYSTORE_BASE64
printf '%s' "$KEYSTORE_PASSWORD" | gh secret set ANDROID_KEYSTORE_PASSWORD
printf '%s' "$KEYSTORE_PASSWORD" | gh secret set ANDROID_KEY_PASSWORD
printf '%s' "$alias" | gh secret set ANDROID_KEY_ALIAS
echo "Done. A release tag now builds a signed APK."
