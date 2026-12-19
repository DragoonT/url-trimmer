#!/bin/bash
# Build an ad-hoc iPhone IPA on a Mac with Xcode. GitHub's macOS runner uses this script.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VERSION="${APP_VERSION:-0.1.30}"
BUILD="${APP_BUILD:-4}"
MIN_IOS="16.5"
SDK="$(xcrun --sdk iphoneos --show-sdk-path)"
OUT="$ROOT/iOS/dist"
APP="$OUT/Payload/TrimPlaylist.app"

rm -rf "$OUT"
mkdir -p "$APP"

SOURCES=()
while IFS= read -r source; do
  SOURCES+=("$source")
done < <(find "$ROOT/iOS/Sources" -name '*.m' | sort)

xcrun --sdk iphoneos clang \
  -arch arm64 \
  -isysroot "$SDK" \
  -miphoneos-version-min="$MIN_IOS" \
  -fobjc-arc \
  -I "$ROOT/iOS/Sources" \
  "${SOURCES[@]}" \
  -framework UIKit \
  -framework Foundation \
  -framework CoreGraphics \
  -framework ImageIO \
  -framework AVFoundation \
  -framework CoreMedia \
  -framework QuartzCore \
  -framework WebKit \
  -framework MediaPlayer \
  -o "$APP/TrimPlaylist"

cat > "$APP/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key>
  <string>en</string>
  <key>CFBundleDisplayName</key>
  <string>Trim Playlist</string>
  <key>CFBundleExecutable</key>
  <string>TrimPlaylist</string>
  <key>CFBundleIdentifier</key>
  <string>com.dragoon.trimplaylist</string>
  <key>CFBundleInfoDictionaryVersion</key>
  <string>6.0</string>
  <key>CFBundleName</key>
  <string>Trim Playlist</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>${VERSION}</string>
  <key>CFBundleVersion</key>
  <string>${BUILD}</string>
  <key>LSRequiresIPhoneOS</key>
  <true/>
  <key>MinimumOSVersion</key>
  <string>${MIN_IOS}</string>
  <key>UIDeviceFamily</key>
  <array>
    <integer>1</integer>
    <integer>2</integer>
  </array>
  <key>UILaunchScreen</key>
  <dict/>
  <key>UISupportedInterfaceOrientations</key>
  <array>
    <string>UIInterfaceOrientationPortrait</string>
    <string>UIInterfaceOrientationLandscapeLeft</string>
    <string>UIInterfaceOrientationLandscapeRight</string>
  </array>
</dict>
</plist>
EOF

codesign --force --sign - "$APP"
(
  cd "$OUT"
  zip -qry TrimPlaylist-iOS.ipa Payload
)
python3 "$ROOT/iOS/add_url_scheme.py" "$OUT/TrimPlaylist-iOS.ipa"
echo "IPA ready: $OUT/TrimPlaylist-iOS.ipa"
