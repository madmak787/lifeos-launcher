#!/usr/bin/env bash
# Creates the release signing key once and prints the four GitHub secrets to add.
# Keep release.jks and the password safe and OUT of the repository: every update must be
# signed with the same key, or Android will refuse to install it over the old version.
set -euo pipefail
OUT="${1:-$HOME/lifeos-release.jks}"
ALIAS="lifeos"
if [ -e "$OUT" ]; then echo "$OUT already exists, refusing to overwrite."; exit 1; fi
read -rsp "New keystore password (min 8 chars): " PASS; echo
keytool -genkeypair -v -keystore "$OUT" -storetype PKCS12 -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=LIFE.OS Launcher, O=madmak787, C=IN"
echo
echo "Keystore written to $OUT"
echo "Add these repository secrets (Settings > Secrets and variables > Actions), or run:"
echo "  base64 -w0 \"$OUT\" | gh secret set LIFEOS_KEYSTORE_BASE64"
echo "  gh secret set LIFEOS_KEYSTORE_PASSWORD   # paste the password"
echo "  gh secret set LIFEOS_KEY_ALIAS --body $ALIAS"
echo "  gh secret set LIFEOS_KEY_PASSWORD        # same password"
