#!/bin/bash

# SQL Server Profiler Plugin - Build and Install Script
# This script increments the version, builds the plugin, and installs it to DataGrip
#
# Usage:
#   ./build-and-install.sh              # Auto-detect OS
#   ./build-and-install.sh --os macos   # Force macOS mode
#   ./build-and-install.sh --os linux   # Force Linux mode

set -e  # Exit on error

# Parse command-line arguments
OS_TYPE=""
while [[ $# -gt 0 ]]; do
    case $1 in
        --os)
            case $2 in
                macos|darwin) OS_TYPE="Darwin" ;;
                linux) OS_TYPE="Linux" ;;
                *) echo "Error: --os must be 'macos' or 'linux'"; exit 1 ;;
            esac
            shift 2
            ;;
        *)
            echo "Usage: $0 [--os macos|linux]"
            exit 1
            ;;
    esac
done

# Auto-detect if not specified
if [ -z "$OS_TYPE" ]; then
    OS_TYPE="$(uname -s)"
fi

echo "Target OS: $OS_TYPE"

# Helper function for getting file size (cross-platform)
get_file_size() {
    if [ "$OS_TYPE" = "Darwin" ]; then
        stat -f%z "$1" 2>/dev/null || echo 0
    else
        stat -c%s "$1" 2>/dev/null || echo 0
    fi
}

# Get the directory where this script is located
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR"

# Auto-detect DataGrip plugins directory if not already set
if [ -z "$DATAGRIP_PLUGINS_DIR" ]; then
    if [ "$OS_TYPE" = "Darwin" ]; then
        TOOLBOX_BASE="$HOME/Library/Application Support/JetBrains/Toolbox/apps/datagrip"
    else
        TOOLBOX_BASE="$HOME/.local/share/JetBrains/Toolbox/apps/datagrip"
    fi

    if [ -d "$TOOLBOX_BASE" ]; then
        # Find the most recent DataGrip version directory
        DATAGRIP_VERSION=$(find "$TOOLBOX_BASE" -maxdepth 1 -type d -name "ch-*" | sort -V | tail -1)
        DATAGRIP_PLUGINS_DIR="$DATAGRIP_VERSION/plugins"
    else
        echo "Error: Could not find DataGrip Toolbox installation at $TOOLBOX_BASE"
        echo "Please set DATAGRIP_PLUGINS_DIR environment variable"
        exit 1
    fi
fi

BUILD_GRADLE="$PROJECT_DIR/build.gradle.kts"

cd "$PROJECT_DIR"

echo "================================================"
echo "SQL Server Profiler Plugin - Build and Install"
echo "================================================"

# Extract current version
CURRENT_VERSION=$(grep '^version = ' "$BUILD_GRADLE" | sed 's/version = "\(.*\)"/\1/')
echo "Current version: $CURRENT_VERSION"

# Parse version components
IFS='.' read -r MAJOR MINOR PATCH <<< "$CURRENT_VERSION"

# Increment patch version
NEW_PATCH=$((PATCH + 1))
NEW_VERSION="$MAJOR.$MINOR.$NEW_PATCH"

echo "New version: $NEW_VERSION"

# Update version in build.gradle.kts
if [ "$OS_TYPE" = "Darwin" ]; then
    sed -i "" "s/^version = \"$CURRENT_VERSION\"/version = \"$NEW_VERSION\"/" "$BUILD_GRADLE"
else
    sed -i "s/^version = \"$CURRENT_VERSION\"/version = \"$NEW_VERSION\"/" "$BUILD_GRADLE"
fi
echo "✓ Updated build.gradle.kts"

# Check if gradle wrapper JAR exists and is valid (not corrupted/placeholder)
if [ ! -f "gradle/wrapper/gradle-wrapper.jar" ] || [ $(get_file_size "gradle/wrapper/gradle-wrapper.jar") -lt 1000 ]; then
    echo "⚠ Gradle wrapper JAR missing or corrupted, downloading..."
    
    # Extract gradle version from properties file
    GRADLE_VERSION=$(grep 'distributionUrl' gradle/wrapper/gradle-wrapper.properties | sed 's/.*gradle-\(.*\)-bin.zip/\1/')
    
    # Download gradle distribution and extract wrapper jar
    echo "  Downloading Gradle ${GRADLE_VERSION} distribution..."
    curl -sL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-all.zip" -o /tmp/gradle-temp.zip
    
    if [ $? -eq 0 ] && [ -f /tmp/gradle-temp.zip ]; then
        echo "  Extracting gradle-wrapper.jar..."
        unzip -q -j /tmp/gradle-temp.zip "gradle-${GRADLE_VERSION}/lib/plugins/gradle-wrapper-${GRADLE_VERSION}.jar" -d /tmp/
        mv "/tmp/gradle-wrapper-${GRADLE_VERSION}.jar" gradle/wrapper/gradle-wrapper.jar
        rm -f /tmp/gradle-temp.zip
        
        if [ -f "gradle/wrapper/gradle-wrapper.jar" ] && [ $(get_file_size "gradle/wrapper/gradle-wrapper.jar") -gt 1000 ]; then
            echo "✓ Gradle wrapper installed successfully"
        else
            echo "✗ Error: Failed to extract gradle-wrapper.jar"
            exit 1
        fi
    else
        echo "✗ Error: Failed to download Gradle distribution"
        exit 1
    fi
fi

# Build the plugin
echo ""
echo "Building plugin..."
./gradlew buildPlugin -x buildSearchableOptions

# Check if ZIP was created
ZIP_FILE="$PROJECT_DIR/build/distributions/datagrip-sqlserver-profiler-$NEW_VERSION.zip"
if [ ! -f "$ZIP_FILE" ]; then
    echo "✗ Error: ZIP file not found at $ZIP_FILE"
    exit 1
fi

echo "✓ Plugin built successfully"
echo "  ZIP: $ZIP_FILE"

# Install to DataGrip
echo ""
echo "Installing to DataGrip..."

cd /tmp
rm -rf datagrip-sqlserver-profiler
unzip -q "$ZIP_FILE"
rm -rf "$DATAGRIP_PLUGINS_DIR/SQL_Server_Profiler"
mv datagrip-sqlserver-profiler "$DATAGRIP_PLUGINS_DIR/SQL_Server_Profiler"

echo "✓ Plugin installed"

# Verify installation
INSTALLED_JAR="$DATAGRIP_PLUGINS_DIR/SQL_Server_Profiler/lib/instrumented-datagrip-sqlserver-profiler-$NEW_VERSION.jar"
if [ -f "$INSTALLED_JAR" ]; then
    echo "✓ Installation verified"
    echo "  JAR: $INSTALLED_JAR"
else
    echo "✗ Warning: Could not verify installation"
fi

echo ""
echo "================================================"
echo "Build complete! Version: $NEW_VERSION"
echo "================================================"
echo ""
echo "Next steps:"
echo "  1. Restart DataGrip for changes to take effect"
echo "  2. Open the SQL Server Profiler tool window"
echo "  3. Test the profiler"
echo ""
