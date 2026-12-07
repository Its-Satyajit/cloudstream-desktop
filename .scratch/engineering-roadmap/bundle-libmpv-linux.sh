#!/bin/bash
# Linux AppImage Bundle Script for libmpv
# Creates a bundled AppImage with libmpv included

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
APP_DIR="$PROJECT_ROOT/build/appimage/AppDir"

echo "=== Bundling libmpv for Linux AppImage ==="

# Create AppDir structure
mkdir -p "$APP_DIR/usr/lib"
mkdir -p "$APP_DIR/usr/bin"
mkdir -p "$APP_DIR/usr/share/applications"
mkdir -p "$APP_DIR/usr/share/icons"

# Check if libmpv is available on system
if pkg-config --exists libmpv; then
    echo "Found system libmpv, copying..."
    LIBMPV_PATH=$(pkg-config --variable=libdir libmpv)
    cp -v "$LIBMPV_PATH/libmpv.so" "$APP_DIR/usr/lib/"
else
    echo "libmpv not found on system, downloading pre-built..."
    # Download from enkadeploy repository
    LATEST=$(curl -s "https://api.github.com/repos/enkadeploy/mpv-build/releases/latest" | grep -o '"tag_name": *"[^"]*"' | cut -d'"' -f4)
    if [ -n "$LATEST" ]; then
        curl -L "https://github.com/enkadeploy/mpv-build/releases/download/$LATEST/mpv-linux-x86_64.tar.xz" -o /tmp/mpv.tar.xz
        tar -xJf /tmp/mpv.tar.xz -C "$APP_DIR/usr/"
        rm /tmp/mpv.tar.xz
    else
        echo "ERROR: Could not determine latest mpv release"
        exit 1
    fi
fi

# Create AppRun script
cat > "$APP_DIR/AppRun" << 'EOF'
#!/bin/bash
HERE="$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")"
export LD_LIBRARY_PATH="$HERE/usr/lib:$LD_LIBRARY_PATH"
exec "$HERE/usr/bin/java" -jar "$HERE/csd.jar" "$@"
EOF
chmod +x "$APP_DIR/AppRun"

# Create .desktop file
cat > "$APP_DIR/cloudstream.desktop" << 'EOF'
[Desktop Entry]
Name=CloudStream Desktop
Comment=Stream media from various sources
Exec=cloudstream
Icon=cloudstream
Terminal=false
Type=Application
Categories=AudioVideo;Video;
EOF

echo "✓ libmpv bundled successfully!"
echo ""
echo "Next steps:"
echo "1. Build the JAR: ./gradlew :desktopApp:installDist"
echo "2. Copy JAR to AppDir: cp build/libs/*.jar $APP_DIR/csd.jar"
echo "3. Create AppImage: appimagetool $APP_DIR"