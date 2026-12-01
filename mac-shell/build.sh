#!/bin/bash
S="$HOME/Desktop/octo-src/claude-relay/mac/shell"; A="$HOME/Applications/a@.app"; ID="JellsTrip Local Signing"
# one stable local signing identity, so macOS remembers a@'s permissions across rebuilds
if ! security find-certificate -c "$ID" ~/Library/Keychains/login.keychain-db >/dev/null 2>&1; then
  T=$(mktemp -d); cd "$T"
  /usr/bin/openssl req -x509 -newkey rsa:2048 -keyout k.pem -out c.pem -days 3650 -nodes -subj "/CN=$ID" \
    -addext "extendedKeyUsage=codeSigning" -addext "keyUsage=critical,digitalSignature" -addext "basicConstraints=critical,CA:false" >/dev/null 2>&1
  /usr/bin/openssl pkcs12 -export -out id.p12 -inkey k.pem -in c.pem -passout pass:jt >/dev/null 2>&1
  security import id.p12 -k ~/Library/Keychains/login.keychain-db -P jt -T /usr/bin/codesign >/dev/null 2>&1 && echo "signing identity created"
  rm -rf "$T"; cd - >/dev/null
fi
mkdir -p "$A/Contents/MacOS"; cp "$S/Info.plist" "$A/Contents/Info.plist"
swiftc -O -swift-version 5 -o "$A/Contents/MacOS/jt-shell.new" "$S/main.swift" 2>&1 | grep -E "error" -A3 | head -40
if [ -f "$A/Contents/MacOS/jt-shell.new" ]; then mv "$A/Contents/MacOS/jt-shell.new" "$A/Contents/MacOS/jt-shell"
  codesign --force -s "$ID" "$A" 2>&1 | tail -1 || true
  codesign -dv "$A" 2>&1 | grep -E "Authority|Signature" | head -2
  codesign -dv "$A" 2>&1 | grep -q "Authority=$ID" || echo "note: signed without authority line"
  echo BUILT; fi
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$A"
