#!/bin/bash
# builds JellsTrip.app with the Command Line Tools (no Xcode needed) and installs it to ~/Applications
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/JellsTrip.app/Contents/MacOS build/JellsTrip.app/Contents/Resources
swiftc -O -swift-version 5 -parse-as-library -o build/JellsTrip.app/Contents/MacOS/JellsTrip main.swift 2>&1 | grep -v "^$" | head -40 || true
[ -f build/JellsTrip.app/Contents/MacOS/JellsTrip ] || { echo BUILD FAILED; exit 1; }
cat > build/JellsTrip.app/Contents/Info.plist <<'PL'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>in.adi.jellstrip</string>
<key>CFBundleName</key><string>JellsTrip</string>
<key>CFBundleDisplayName</key><string>JellsTrip</string>
<key>CFBundleExecutable</key><string>JellsTrip</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleShortVersionString</key><string>0.1</string>
<key>CFBundleVersion</key><string>1</string>
<key>LSMinimumSystemVersion</key><string>13.0</string>
<key>LSUIElement</key><true/>
<key>NSLocationWhenInUseUsageDescription</key><string>macOS shows Wi-Fi network names only to apps with Location, needed to join your phone’s hotspot.</string>
<key>NSLocationUsageDescription</key><string>Needed to join your phone’s hotspot.</string>
<key>CFBundleIconFile</key><string>AppIcon</string>
<key>NSBluetoothAlwaysUsageDescription</key><string>Shows the battery of your headphones to your other devices.</string>
<key>NSAppTransportSecurity</key><dict><key>NSAllowsArbitraryLoads</key><true/></dict>
</dict></plist>
PL
cp AppIcon.icns build/JellsTrip.app/Contents/Resources/ 2>/dev/null
# the Now Playing helper (any app's music)
clang -dynamiclib -O2 -framework CoreFoundation -o build/JellsTrip.app/Contents/Resources/libjtnp.dylib np.c && cp np.pl build/JellsTrip.app/Contents/Resources/
perl -e "alarm 60; exec @ARGV" codesign --force --sign "JellsTrip Local" build/JellsTrip.app 2>/dev/null && echo SIGNED-STABLE || codesign --force --sign - build/JellsTrip.app
pkill -x JellsTrip 2>/dev/null || true
mkdir -p ~/Applications && rm -rf ~/Applications/JellsTrip.app && cp -R build/JellsTrip.app ~/Applications/
# start with the Mac
mkdir -p ~/Library/LaunchAgents
cat > ~/Library/LaunchAgents/in.adi.jellstrip.plist <<PL
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>Label</key><string>in.adi.jellstrip</string>
<key>ProgramArguments</key><array><string>/usr/bin/open</string><string>-a</string><string>$HOME/Applications/JellsTrip.app</string></array>
<key>RunAtLoad</key><true/>
</dict></plist>
PL
open ~/Applications/JellsTrip.app
echo INSTALLED
