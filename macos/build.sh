#!/bin/sh
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
APP_DIR="$SCRIPT_DIR/build/DroidHarbor.app"
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
export DEVELOPER_DIR

mkdir -p "$APP_DIR/Contents/MacOS"
mkdir -p "$APP_DIR/Contents/Resources"
mkdir -p "$SCRIPT_DIR/build/module-cache"
xcrun swiftc \
  -parse-as-library \
  -module-cache-path "$SCRIPT_DIR/build/module-cache" \
  -target arm64-apple-macos15.0 \
  -framework SwiftUI -framework AppKit -framework Network -framework UserNotifications -framework ServiceManagement -framework CryptoKit -framework CoreImage -framework Security \
  "$SCRIPT_DIR/Sources/DroidHarborApp.swift" \
  -o "$APP_DIR/Contents/MacOS/DroidHarbor"
cp "$SCRIPT_DIR/Info.plist" "$APP_DIR/Contents/Info.plist"
xcrun actool "$SCRIPT_DIR/Resources/Assets.xcassets" --compile "$APP_DIR/Contents/Resources" --platform macosx --minimum-deployment-target 15.0 --app-icon AppIcon --output-partial-info-plist "$SCRIPT_DIR/build/asset-info.plist"
codesign --force --deep --sign - "$APP_DIR"
echo "$APP_DIR"
