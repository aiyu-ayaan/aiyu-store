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
  cp -n "$keystore" "$keystore.before-$alias"
  keytool -genkeypair -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD -keypass:env KEYSTORE_PASSWORD \
    -alias "$alias" -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Aiyu Store"
  echo "Made the key $alias. Back up $keystore: without it no update of the app can be installed."
fi
(umask 077; printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' "$keystore" "$KEYSTORE_PASSWORD" "$alias" "$KEYSTORE_PASSWORD" > keystore.properties)
base64 -w0 "$keystore" | gh secret set ANDROID_KEYSTORE_BASE64
printf '%s' "$KEYSTORE_PASSWORD" | gh secret set ANDROID_KEYSTORE_PASSWORD
printf '%s' "$KEYSTORE_PASSWORD" | gh secret set ANDROID_KEY_PASSWORD
printf '%s' "$alias" | gh secret set ANDROID_KEY_ALIAS
echo "Done. A release tag now builds a signed APK."
