#!/bin/bash
#
# MTA Control Center - Build Installers Script
# Creates native installers for Windows, macOS, and Linux
#
# Usage:
#   ./build-installers.sh [platform]
#
# Platforms:
#   all     - Build for current platform (auto-detected)
#   linux   - Build .deb package
#   rpm     - Build .rpm package
#   windows - Build .msi installer (requires Windows)
#   mac     - Build .dmg installer (requires macOS)
#   jar     - Build shaded JAR only
#

set -e

VERSION="1.1.0"
APP_NAME="MTA Control Center"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

print_header() {
    echo ""
    echo -e "${BLUE}================================================${NC}"
    echo -e "${BLUE}  $1${NC}"
    echo -e "${BLUE}================================================${NC}"
    echo ""
}

print_success() {
    echo -e "${GREEN}✓ $1${NC}"
}

print_warning() {
    echo -e "${YELLOW}⚠ $1${NC}"
}

print_error() {
    echo -e "${RED}✗ $1${NC}"
}

check_requirements() {
    print_header "Checking Requirements"

    # Check Java version
    if ! command -v java &> /dev/null; then
        print_error "Java not found. Please install JDK 21 or later."
        exit 1
    fi

    JAVA_VERSION=$(java -version 2>&1 | head -n 1 | cut -d'"' -f2 | cut -d'.' -f1)
    if [ "$JAVA_VERSION" -lt 21 ]; then
        print_error "Java 21+ required. Found: Java $JAVA_VERSION"
        exit 1
    fi
    print_success "Java $JAVA_VERSION found"

    # Check Maven
    if ! command -v mvn &> /dev/null; then
        print_error "Maven not found. Please install Maven 3.6+."
        exit 1
    fi
    print_success "Maven found"

    # Check jpackage
    if ! command -v jpackage &> /dev/null; then
        print_warning "jpackage not in PATH. Will use Maven plugin."
    else
        print_success "jpackage found"
    fi
}

detect_platform() {
    case "$(uname -s)" in
        Linux*)     PLATFORM="linux";;
        Darwin*)    PLATFORM="mac";;
        CYGWIN*|MINGW*|MSYS*) PLATFORM="windows";;
        *)          PLATFORM="unknown";;
    esac
    echo "$PLATFORM"
}

build_shaded_jar() {
    print_header "Building Shaded JAR"

    mvn clean package -DskipTests -q

    if [ -f "target/mta-control-center-${VERSION}-shaded.jar" ]; then
        print_success "Shaded JAR created: target/mta-control-center-${VERSION}-shaded.jar"
        JAR_SIZE=$(du -h "target/mta-control-center-${VERSION}-shaded.jar" | cut -f1)
        echo "    Size: $JAR_SIZE"
    else
        print_error "Failed to create shaded JAR"
        exit 1
    fi
}

build_linux_deb() {
    print_header "Building Linux DEB Package"

    # Check for dpkg (required for DEB)
    if ! command -v dpkg &> /dev/null; then
        print_warning "dpkg not found. Cannot build DEB package."
        return 1
    fi

    mvn jpackage:jpackage@linux-deb -Plinux-deb -q || mvn jpackage:jpackage -Plinux-deb -q

    DEB_FILE=$(find target/installer -name "*.deb" 2>/dev/null | head -1)
    if [ -n "$DEB_FILE" ]; then
        print_success "DEB package created: $DEB_FILE"
        DEB_SIZE=$(du -h "$DEB_FILE" | cut -f1)
        echo "    Size: $DEB_SIZE"
    else
        print_error "Failed to create DEB package"
    fi
}

build_linux_rpm() {
    print_header "Building Linux RPM Package"

    # Check for rpmbuild (required for RPM)
    if ! command -v rpmbuild &> /dev/null; then
        print_warning "rpmbuild not found. Cannot build RPM package."
        print_warning "Install with: sudo apt install rpm (Debian/Ubuntu)"
        return 1
    fi

    mvn jpackage:jpackage -Plinux-rpm -q

    RPM_FILE=$(find target/installer -name "*.rpm" 2>/dev/null | head -1)
    if [ -n "$RPM_FILE" ]; then
        print_success "RPM package created: $RPM_FILE"
        RPM_SIZE=$(du -h "$RPM_FILE" | cut -f1)
        echo "    Size: $RPM_SIZE"
    else
        print_error "Failed to create RPM package"
    fi
}

build_windows_msi() {
    print_header "Building Windows MSI Installer"

    if [ "$(detect_platform)" != "windows" ]; then
        print_warning "MSI can only be built on Windows"
        return 1
    fi

    mvn jpackage:jpackage -Pwindows-msi -q

    MSI_FILE=$(find target/installer -name "*.msi" 2>/dev/null | head -1)
    if [ -n "$MSI_FILE" ]; then
        print_success "MSI installer created: $MSI_FILE"
    else
        print_error "Failed to create MSI installer"
    fi
}

build_windows_exe() {
    print_header "Building Windows EXE Installer"

    if [ "$(detect_platform)" != "windows" ]; then
        print_warning "EXE can only be built on Windows"
        return 1
    fi

    mvn jpackage:jpackage -Pwindows-exe -q

    EXE_FILE=$(find target/installer -name "*.exe" 2>/dev/null | head -1)
    if [ -n "$EXE_FILE" ]; then
        print_success "EXE installer created: $EXE_FILE"
    else
        print_error "Failed to create EXE installer"
    fi
}

build_mac_dmg() {
    print_header "Building macOS DMG"

    if [ "$(detect_platform)" != "mac" ]; then
        print_warning "DMG can only be built on macOS"
        return 1
    fi

    mvn jpackage:jpackage -Pmac-dmg -q

    DMG_FILE=$(find target/installer -name "*.dmg" 2>/dev/null | head -1)
    if [ -n "$DMG_FILE" ]; then
        print_success "DMG created: $DMG_FILE"
    else
        print_error "Failed to create DMG"
    fi
}

build_mac_pkg() {
    print_header "Building macOS PKG"

    if [ "$(detect_platform)" != "mac" ]; then
        print_warning "PKG can only be built on macOS"
        return 1
    fi

    mvn jpackage:jpackage -Pmac-pkg -q

    PKG_FILE=$(find target/installer -name "*.pkg" 2>/dev/null | head -1)
    if [ -n "$PKG_FILE" ]; then
        print_success "PKG created: $PKG_FILE"
    else
        print_error "Failed to create PKG"
    fi
}

build_all_for_platform() {
    PLATFORM=$(detect_platform)

    print_header "Building for $PLATFORM"

    case "$PLATFORM" in
        linux)
            build_linux_deb
            build_linux_rpm
            ;;
        mac)
            build_mac_dmg
            build_mac_pkg
            ;;
        windows)
            build_windows_msi
            build_windows_exe
            ;;
        *)
            print_error "Unknown platform: $PLATFORM"
            exit 1
            ;;
    esac
}

print_summary() {
    print_header "Build Summary"

    echo "Installers created in: target/installer/"
    echo ""

    if [ -d "target/installer" ]; then
        ls -lh target/installer/ 2>/dev/null || echo "No installers found"
    fi

    echo ""
    echo -e "${GREEN}Build completed successfully!${NC}"
    echo ""
    echo "Installation instructions:"
    echo "  Linux DEB:  sudo dpkg -i target/installer/*.deb"
    echo "  Linux RPM:  sudo rpm -i target/installer/*.rpm"
    echo "  Windows:    Double-click the .msi or .exe file"
    echo "  macOS:      Open the .dmg and drag to Applications"
}

# Main
print_header "$APP_NAME v$VERSION - Installer Builder"

check_requirements

TARGET=${1:-all}

case "$TARGET" in
    jar)
        build_shaded_jar
        ;;
    linux|deb)
        build_shaded_jar
        build_linux_deb
        ;;
    rpm)
        build_shaded_jar
        build_linux_rpm
        ;;
    windows|msi)
        build_shaded_jar
        build_windows_msi
        ;;
    exe)
        build_shaded_jar
        build_windows_exe
        ;;
    mac|dmg)
        build_shaded_jar
        build_mac_dmg
        ;;
    pkg)
        build_shaded_jar
        build_mac_pkg
        ;;
    all)
        build_shaded_jar
        build_all_for_platform
        ;;
    *)
        echo "Usage: $0 [jar|linux|rpm|windows|exe|mac|pkg|all]"
        exit 1
        ;;
esac

print_summary
