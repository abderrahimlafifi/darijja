#!/usr/bin/env bash
# Creates the release signing key (mytube-release.jks) and keystore.properties with its
# passwords. Both files are git ignored. Run once, then keep backups of both files:
# Android only installs updates signed with the same key.
set -euo pipefail
cd "$(dirname "$0")/.."

KEYSTORE="${KEYSTORE:-mytube-release.jks}"
ALIAS="${ALIAS:-mytube}"

if [ -e keystore.properties ] || [ -e "$KEYSTORE" ]; then
  echo "keystore.properties or $KEYSTORE already exists. Not overwriting it:"
  echo "a new key would stop your installed app from accepting updates."
  exit 1
fi
if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool not found. Install a JDK first (macOS: brew install --cask temurin@21)."
  exit 1
fi

# One random password for both the store and the key (PKCS12 keystores require them to match).
# Read a fixed amount of random bytes first: piping /dev/urandom straight into head would
# kill tr with SIGPIPE, which pipefail turns into a failure.
RANDOM_CHARS="$(head -c 1024 /dev/urandom | LC_ALL=C tr -dc 'A-Za-z0-9')"
PASSWORD="${RANDOM_CHARS:0:32}"
if [ "${#PASSWORD}" -lt 32 ]; then
  echo "Could not generate a password. Please try again."
  exit 1
fi

keytool -genkeypair \
  -keystore "$KEYSTORE" -storetype PKCS12 \
  -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PASSWORD" -keypass "$PASSWORD" \
  -dname "CN=MyTube, O=Personal" >/dev/null

umask 077
cat > keystore.properties <<PROPS
storeFile=$KEYSTORE
storePassword=$PASSWORD
keyAlias=$ALIAS
keyPassword=$PASSWORD
PROPS
chmod 600 keystore.properties "$KEYSTORE"

echo "Created $KEYSTORE and keystore.properties in $(pwd)."
echo "Back up both files somewhere safe (a password manager works). Neither is committed to git."
echo
echo "For the GitHub Actions build, add these repository secrets:"
echo "  MYTUBE_KEYSTORE_BASE64    output of: base64 < $KEYSTORE | tr -d '\\n'"
echo "  MYTUBE_KEYSTORE_PASSWORD  storePassword from keystore.properties"
echo "  MYTUBE_KEY_ALIAS          $ALIAS"
echo "  MYTUBE_KEY_PASSWORD       keyPassword from keystore.properties"
