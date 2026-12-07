#!/bin/bash
# libmpv Installation Script for CloudStream Desktop
# Run this script before running the application

set -e

OS=$(uname -s)

case "$OS" in
    Linux*)
        echo "Installing libmpv for Linux..."
        if command -v apt-get &> /dev/null; then
            # Debian/Ubuntu
            sudo apt-get update
            sudo apt-get install -y libmpv-dev libgl1-mesa-dev
        elif command -v dnf &> /dev/null; then
            # Fedora/RHEL
            sudo dnf install -y mpv-devel mesa-libGL-devel
        elif command -v pacman &> /dev/null; then
            # Arch Linux
            sudo pacman -S --noconfirm mpv
        else
            echo "ERROR: Unsupported Linux distribution"
            echo "Please install libmpv-dev manually"
            exit 1
        fi
        echo "✓ libmpv installed successfully"
        ;;
        
    Darwin*)
        echo "Installing libmpv for macOS..."
        if command -v brew &> /dev/null; then
            brew install mpv
        else
            echo "ERROR: Homebrew not found"
            echo "Please install libmpv manually or install Homebrew first"
            exit 1
        fi
        echo "✓ libmpv installed successfully"
        ;;
        
    MINGW*|MSYS*|CYGWIN*)
        echo "Windows detected"
        echo ""
        echo "For Windows, you need to install mpv:"
        echo "1. Download mpv from: https://mpv.io/installation/"
        echo "2. Extract mpv.dll to your application directory"
        echo "3. Or place mpv.dll in a directory in PATH"
        echo ""
        echo "Alternatively, download a pre-built package from:"
        echo "https://github.com/stax97/mpv-windows-build/releases"
        echo ""
        echo "✓ Please complete Windows installation manually"
        ;;
        
    *)
        echo "ERROR: Unsupported operating system: $OS"
        exit 1
        ;;
esac

echo ""
echo "Installation complete!"
echo "Verify with: pkg-config --libs --cflags libmpv"