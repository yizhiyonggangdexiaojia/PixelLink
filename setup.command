#!/bin/zsh
set -e
cd "${0:A:h}"
umask 077
mkdir -p private
if [[ ! -f private/key.pem && ! -f private/cert.pem ]]; then
  openssl req -x509 -newkey rsa:2048 -nodes -keyout private/key.pem -out private/cert.pem -days 1825 -subj /CN=PixelLink
fi
openssl x509 -in private/cert.pem -noout -checkend 0
test -s private/key.pem
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
address="${PIXELLINK_SERVER:-$(/usr/sbin/ipconfig getifaddr en0 2>/dev/null || true)}"
./gradlew :app:assembleRelease "-PpixelLinkServer=${address:-desk.local}"
cp app/build/outputs/apk/release/app-release.apk PixelLink.apk
