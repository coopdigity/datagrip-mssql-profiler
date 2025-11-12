#!/bin/bash

# SQL Server Profiler Plugin - Build and Install Script
# This script increments the version, builds the plugin, and installs it to DataGrip

set -e  # Exit on error

# Get the directory where this script is located
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR"

# Auto-detect DataGrip plugins directory
if [ -d "$HOME/.local/share/JetBrains/Toolbox/apps/datagrip" ]; then
    # Find the most recent DataGrip version directory
    DATAGRIP_VERSION=$(find "$HOME/.local/share/JetBrains/Toolbox/apps/datagrip" -maxdepth 1 -type d -name "ch-*" | sort -V | tail -1)
    DATAGRIP_PLUGINS_DIR="$DATAGRIP_VERSION/plugins"
else
    echo "Error: Could not find DataGrip Toolbox installation"
    echo "Please set DATAGRIP_PLUGINS_DIR manually in this script"
    exit 1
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
sed -i "s/^version = \"$CURRENT_VERSION\"/version = \"$NEW_VERSION\"/" "$BUILD_GRADLE"
echo "✓ Updated build.gradle.kts"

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
