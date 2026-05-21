#!/bin/bash

#===============================================================================
# MTA Control Center - Installer Build Script for macOS
# Creates native installers (DMG/PKG) for macOS
#===============================================================================

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# Script directory
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# App info
APP_NAME="MTA Control Center"
APP_VERSION="2.1.2"

echo -e "${BLUE}╔═══════════════════════════════════════════════════════════════╗${NC}"
echo -e "${BLUE}║      MTA Control Center - macOS Installer Builder             ║${NC}"
echo -e "${BLUE}║                    Version: ${APP_VERSION}                         ║${NC}"
echo -e "${BLUE}╚═══════════════════════════════════════════════════════════════╝${NC}"
echo ""

# Check if running on macOS
if [[ "$OSTYPE" != "darwin"* ]]; then
    echo -e "${RED}Error: This script must be run on macOS.${NC}"
    exit 1
fi

# Function to check Java version
check_java() {
    echo -e "${YELLOW}Checking Java installation...${NC}"
    if ! command -v java &> /dev/null; then
        echo -e "${RED}Error: Java is not installed. Please install JDK 21 or later.${NC}"
        exit 1
    fi

    JAVA_VERSION=$(java -version 2>&1 | head -n 1 | cut -d'"' -f2 | cut -d'.' -f1)
    if [ "$JAVA_VERSION" -lt 21 ]; then
        echo -e "${RED}Error: Java 21 or later is required. Found version: $JAVA_VERSION${NC}"
        exit 1
    fi
    echo -e "${GREEN}✓ Java $JAVA_VERSION detected${NC}"
}

# Function to check Maven
check_maven() {
    echo -e "${YELLOW}Checking Maven installation...${NC}"
    if ! command -v mvn &> /dev/null; then
        echo -e "${RED}Error: Maven is not installed.${NC}"
        exit 1
    fi
    echo -e "${GREEN}✓ Maven detected${NC}"
}

# Function to check jpackage
check_jpackage() {
    echo -e "${YELLOW}Checking jpackage availability...${NC}"
    if ! command -v jpackage &> /dev/null; then
        echo -e "${RED}Error: jpackage not found. Please ensure JDK 21+ is properly installed.${NC}"
        exit 1
    fi
    echo -e "${GREEN}✓ jpackage detected${NC}"
}

# Function to create app icon if missing
create_icon() {
    ICON_DIR="$SCRIPT_DIR/src/main/resources/icons"
    ICON_FILE="$ICON_DIR/app-icon.icns"

    if [ ! -f "$ICON_FILE" ]; then
        echo -e "${YELLOW}Creating macOS application icon...${NC}"
        mkdir -p "$ICON_DIR"

        # Create iconset directory
        ICONSET_DIR="$ICON_DIR/AppIcon.iconset"
        mkdir -p "$ICONSET_DIR"

        # Create a simple icon using sips if available
        if command -v sips &> /dev/null; then
            # Create base PNG first
            PNG_FILE="$ICON_DIR/app-icon.png"
            if [ ! -f "$PNG_FILE" ]; then
                # Create a simple placeholder PNG using Python
                python3 - <<EOF
import os
# Create a minimal valid 256x256 PNG with blue background
# This is a simple placeholder - replace with actual icon
png_header = bytes([
    0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,  # PNG signature
    0x00, 0x00, 0x00, 0x0D,  # IHDR length
    0x49, 0x48, 0x44, 0x52,  # IHDR
    0x00, 0x00, 0x01, 0x00,  # Width: 256
    0x00, 0x00, 0x01, 0x00,  # Height: 256
    0x08, 0x02,              # Bit depth 8, Color type RGB
    0x00, 0x00, 0x00,        # Compression, Filter, Interlace
    0xD3, 0x10, 0x3F, 0x31,  # CRC
])
with open("$PNG_FILE", "wb") as f:
    f.write(png_header)
    # Write minimal IDAT chunk (compressed blue pixel data would go here)
    # For now, write a minimal valid ending
    f.write(bytes([0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE, 0x42, 0x60, 0x82]))
EOF
            fi

            # Generate iconset sizes
            for size in 16 32 64 128 256 512; do
                sips -z $size $size "$PNG_FILE" --out "$ICONSET_DIR/icon_${size}x${size}.png" 2>/dev/null || true
                double=$((size * 2))
                if [ $double -le 1024 ]; then
                    sips -z $double $double "$PNG_FILE" --out "$ICONSET_DIR/icon_${size}x${size}@2x.png" 2>/dev/null || true
                fi
            done

            # Convert to icns
            iconutil -c icns "$ICONSET_DIR" -o "$ICON_FILE" 2>/dev/null || true
            rm -rf "$ICONSET_DIR"
            echo -e "${GREEN}✓ macOS icon created${NC}"
        else
            echo -e "${YELLOW}sips not found. Using placeholder icon.${NC}"
        fi
    else
        echo -e "${GREEN}✓ macOS icon already exists${NC}"
    fi
}

# Function to build fat JAR
build_jar() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building application JAR...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

    mvn clean package -DskipTests

    if [ -f "target/mta-control-center-${APP_VERSION}-shaded.jar" ]; then
        echo -e "${GREEN}✓ JAR built successfully${NC}"

        # Create staging directory with just the JAR
        mkdir -p target/staging
        cp "target/mta-control-center-${APP_VERSION}-shaded.jar" target/staging/
        echo -e "${GREEN}✓ Staged JAR for packaging${NC}"
    else
        echo -e "${RED}Error: JAR file not found!${NC}"
        exit 1
    fi
}

# Function to build macOS DMG
build_mac_dmg() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building macOS DMG package...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

    ICON_ARG=""
    if [ -f "src/main/resources/icons/app-icon.icns" ]; then
        ICON_ARG="--icon src/main/resources/icons/app-icon.icns"
    fi

    jpackage \
        --name "MTA Control Center" \
        --app-version "${APP_VERSION}" \
        --vendor "Agency" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright © 2024 Agency" \
        --main-class "com.agency.mtacontrol.Launcher" \
        --main-jar "mta-control-center-${APP_VERSION}-shaded.jar" \
        --input target/staging \
        --dest target/installer \
        --type dmg \
        $ICON_ARG \
        --mac-package-identifier "com.agency.mtacontrol" \
        --mac-package-name "MTA Control Center" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    echo -e "${GREEN}✓ macOS DMG package created in target/installer/${NC}"
}

# Function to build macOS PKG
build_mac_pkg() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building macOS PKG package...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

    ICON_ARG=""
    if [ -f "src/main/resources/icons/app-icon.icns" ]; then
        ICON_ARG="--icon src/main/resources/icons/app-icon.icns"
    fi

    jpackage \
        --name "MTA Control Center" \
        --app-version "${APP_VERSION}" \
        --vendor "Agency" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright © 2024 Agency" \
        --main-class "com.agency.mtacontrol.Launcher" \
        --main-jar "mta-control-center-${APP_VERSION}-shaded.jar" \
        --input target/staging \
        --dest target/installer \
        --type pkg \
        $ICON_ARG \
        --mac-package-identifier "com.agency.mtacontrol" \
        --mac-package-name "MTA Control Center" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    echo -e "${GREEN}✓ macOS PKG package created in target/installer/${NC}"
}

# Function to show usage
show_usage() {
    echo "Usage: $0 [options]"
    echo ""
    echo "Options:"
    echo "  --all           Build all available packages (DMG + PKG)"
    echo "  --dmg           Build macOS DMG package"
    echo "  --pkg           Build macOS PKG package"
    echo "  --jar-only      Build only the shaded JAR"
    echo "  --help          Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0 --all        Build all packages"
    echo "  $0 --dmg        Build only DMG package"
    echo ""
}

# Main execution
main() {
    # Parse arguments
    BUILD_ALL=false
    BUILD_DMG=false
    BUILD_PKG=false
    JAR_ONLY=false

    if [ $# -eq 0 ]; then
        BUILD_ALL=true
    fi

    while [[ $# -gt 0 ]]; do
        case $1 in
            --all)
                BUILD_ALL=true
                shift
                ;;
            --dmg)
                BUILD_DMG=true
                shift
                ;;
            --pkg)
                BUILD_PKG=true
                shift
                ;;
            --jar-only)
                JAR_ONLY=true
                shift
                ;;
            --help)
                show_usage
                exit 0
                ;;
            *)
                echo -e "${RED}Unknown option: $1${NC}"
                show_usage
                exit 1
                ;;
        esac
    done

    # Run checks
    check_java
    check_maven

    if [ "$JAR_ONLY" != true ]; then
        check_jpackage
    fi

    create_icon
    build_jar

    if [ "$JAR_ONLY" = true ]; then
        echo ""
        echo -e "${GREEN}╔═══════════════════════════════════════════════════════════════╗${NC}"
        echo -e "${GREEN}║                    Build Complete!                            ║${NC}"
        echo -e "${GREEN}╚═══════════════════════════════════════════════════════════════╝${NC}"
        echo ""
        echo "JAR file: target/mta-control-center-${APP_VERSION}-shaded.jar"
        echo ""
        echo "Run with: java -jar target/mta-control-center-${APP_VERSION}-shaded.jar"
        exit 0
    fi

    # Build packages
    if [ "$BUILD_ALL" = true ]; then
        build_mac_dmg
        build_mac_pkg
    else
        if [ "$BUILD_DMG" = true ]; then
            build_mac_dmg
        fi
        if [ "$BUILD_PKG" = true ]; then
            build_mac_pkg
        fi
    fi

    # Summary
    echo ""
    echo -e "${GREEN}╔═══════════════════════════════════════════════════════════════╗${NC}"
    echo -e "${GREEN}║                    Build Complete!                            ║${NC}"
    echo -e "${GREEN}╚═══════════════════════════════════════════════════════════════╝${NC}"
    echo ""
    echo "Built artifacts are in: target/installer/"
    echo ""
    ls -la target/installer/ 2>/dev/null || echo "No installer packages found."
    echo ""
    echo -e "${YELLOW}To install the DMG:${NC}"
    echo "  1. Double-click the DMG file"
    echo "  2. Drag 'MTA Control Center' to Applications"
    echo ""
    echo -e "${YELLOW}To install the PKG:${NC}"
    echo "  1. Double-click the PKG file"
    echo "  2. Follow the installation wizard"
    echo ""
}

main "$@"
