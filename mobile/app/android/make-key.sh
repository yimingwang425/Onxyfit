#!/bin/sh
# Makes the key that signs the Android app, once. Run it on your own computer (macOS or Linux), outside the repository:
#   sh make-key.sh
# Keep onyxfit.p12 and its password somewhere safe: without them nobody can update the app that people have installed.
set -e
[ -e onyxfit.p12 ] && { echo "onyxfit.p12 is already here"; exit 1; }
printf 'A password for the key (at least 8 letters and digits): '; [ -t 0 ] && stty -echo; read -r PASS; [ -t 0 ] && stty echo; echo
[ ${#PASS} -ge 8 ] || { echo "Too short"; exit 1; }
export PASS
DIR=$(mktemp -d); trap 'rm -rf "$DIR"' EXIT
openssl req -x509 -newkey rsa:2048 -sha256 -days 18250 -nodes -subj "/CN=OnyxFit" -keyout "$DIR/key.pem" -out "$DIR/cert.pem" 2>/dev/null
openssl pkcs12 -export -name onyxfit -inkey "$DIR/key.pem" -in "$DIR/cert.pem" -out onyxfit.p12 -passout env:PASS
base64 < onyxfit.p12 | tr -d '\n' > onyxfit.p12.txt
echo "Made onyxfit.p12 (keep it) and onyxfit.p12.txt (paste it into the ANDROID_KEYSTORE_BASE64 secret, then delete it)."
