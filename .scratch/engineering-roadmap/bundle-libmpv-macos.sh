#!/bin/bash
# macOS App Bundle Script for libmpv
# Creates a proper .app bundle with mpv included

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
APP_NAME="CloudStream Desktop"
APP_BUNDLE="$PROJECT_ROOT/build/macos/$APP_NAME.app"
CONTENT_DIR="$APP_BUNDLE/Contents"

echo "=== Bundling mpv for macOS ==="

# Create app bundle structure
mkdir -p "$CONTENT_DIR/MacOS"
mkdir -p "$CONTENT_DIR/Frameworks"
mkdir -p "$CONTENT_DIR/Resources"
mkdir -p "$CONTENT_DIR/Info"

# Check for mpv via Homebrew
if command -v brew &> /dev/null; then
    echo "Found Homebrew, ensuring mpv is installed..."
    brew list mpv &>/dev/null || brew install mpv
    
    # Get mpv paths
    MPV_PREFIX=$(brew --prefix mpv)
    MPV_DYLIB="$MPV_PREFIX/lib/libmpv.dylib"
    MPV_HEADERS="$MPV_PREFIX/include/libmpv.h"
    
    if [ -f "$MPV_DYLIB" ]; then
        echo "Copying libmpv.dylib..."
        cp -v "$MPV_DYLIB" "$CONTENT_DIR/Frameworks/"
        
        # Fix library paths for bundling
        if command -v dyld_bundler_prefix &> /dev/null; then
            dyld_bundler_prefix -b -x "$CONTENT_DIR/Frameworks/libmpv.dylib"
        fi
    else
        echo "WARNING: libmpv.dylib not found at $MPV_DYLIB"
    fi
else
    echo "WARNING: Homebrew not found, checking system mpv..."
    if [ -f "/usr/local/lib/libmpv.dylib" ]; then
        cp -v "/usr/local/lib/libmpv.dylib" "$CONTENT_DIR/Frameworks/"
    elif [ -f "/opt/homebrew/lib/libmpv.dylib" ]; then
        cp -v "/opt/homebrew/lib/libmpv.dylib" "$CONTENT_DIR/Frameworks/"
    else
        echo "ERROR: libmpv.dylib not found. Please install via: brew install mpv"
        exit 1
    fi
fi

# Create Info.plist
cat > "$CONTENT_DIR/Info.plist" << EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleExecutable</key>
    <string>cloudstream</string>
    <key>CFBundleIdentifier</key>
    <string>com.example.cloudstream</string>
    <key>CFBundleName</key>
    <string>$APP_NAME</string>
    <key>CFBundleVersion</key>
    <string>1.0.0</string>
    <key>CFBundleShortVersionString</key>
    <string>1.0.0</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>LSMinimumSystemVersion</key>
    <string>10.14.0</string>
    <key>NSHighResolutionCapable</key>
    <true/>
</dict>
</plist>
EOF

# Create launcher script
cat > "$CONTENT_DIR/MacOS/cloudstream" << 'EOF'
#!/bin/bash
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_ROOT="$(dirname "$SCRIPT_DIR")"
LIB_DIR="$APP_ROOT/Frameworks"

# Set library path for bundled mpv
export DYLD_LIBRARY_PATH="$LIB_DIR:$DYLD_LIBRARY_PATH"

# Find the JAR file
JAR_FILE=$(find "$APP_ROOT" -name "*.jar" | head -1)

if [ -z "$JAR_FILE" ]; then
    echo "ERROR: Application JAR not found"
    exit 1
fi

exec java -jar "$JAR_FILE" "$@"
EOF
chmod +x "$CONTENT_DIR/MacOS/cloudstream"

# Create launcher stub (C wrapper for macOS app conventions)
cat > "$CONTENT_DIR/MacOS/cloudstream" << EOF
#!/bin/bash
# CloudStream Desktop Launcher
SCRIPT_DIR="\$(cd "\$(dirname "\$0")" && pwd)"
APP_ROOT="\$(dirname "\$SCRIPT_DIR")"
LIB_DIR="\$APP_ROOT/Frameworks"

# Set library path for bundled mpv
export DYLD_LIBRARY_PATH="\$LIB_DIR:\$DYLD_LIBRARY_PATH"

# Find and run the JAR
JAR_FILE=\$(find "\$APP_ROOT" -name "*.jar" | head -1)

if [ -z "\$JAR_FILE" ]; then
    echo "ERROR: Application JAR not found"
    exit 1
fi

exec java -jar "\$JAR_FILE" "\$@"
EOF
chmod +x "$CONTENT_DIR/MacOS/cloudstream"

echo "✓ macOS app bundle structure created!"
echo ""
echo "Next steps:"
echo "1. Build JAR: ./gradlew :desktopApp:installDist"
echo "2. Copy JAR: cp build/libs/*.jar $CONTENT_DIR/MacOS/"
echo "3. Create distribution: cd $PROJECT_ROOT/build/macos && zip -r CloudStream-Desktop.zip \"CloudStream Desktop.app\""
echo ""
echo "Or use app build tool:"
echo "  cd $PROJECT_ROOT && ./gradlew :desktopApp:bundle"

echo ""
echo "NOTE: For proper code signing and notarization, add:"
echo "  codesign --deep --force --verify --verbose --sign 'Developer ID Application: Your Name' $APP_BUNDLE"