#!/bin/bash
#
# MTA Control Center - Linux Build Script
# Creates DEB, RPM, and AppImage packages
#

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
BUILD_DIR="$PROJECT_DIR/target"
STAGING_DIR="$BUILD_DIR/staging"
DIST_DIR="$PROJECT_DIR/dist"
APP_NAME="MTA Control Center"
APP_VERSION="1.1.0"
MAIN_JAR="mta-control-center-${APP_VERSION}-shaded.jar"
ICON_PATH="$PROJECT_DIR/src/main/resources/icons/app-icon.png"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

print_header() {
    echo -e "${BLUE}========================================${NC}"
    echo -e "${BLUE}  $1${NC}"
    echo -e "${BLUE}========================================${NC}"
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

# Check Java version
check_java() {
    print_header "Checking Java Installation"

    if ! command -v java &> /dev/null; then
        print_error "Java is not installed. Please install JDK 21 or later."
        exit 1
    fi

    JAVA_VERSION=$(java -version 2>&1 | head -n 1 | cut -d'"' -f2 | cut -d'.' -f1)
    if [ "$JAVA_VERSION" -lt 21 ]; then
        print_error "Java 21 or later is required. Found version: $JAVA_VERSION"
        exit 1
    fi

    print_success "Java $JAVA_VERSION found"

    # Check for jpackage
    if ! command -v jpackage &> /dev/null; then
        print_error "jpackage not found. Make sure JDK 21+ is properly installed."
        exit 1
    fi
    print_success "jpackage found"
}

# Build the application
build_app() {
    print_header "Building Application"

    cd "$PROJECT_DIR"

    echo "Running Maven build..."
    mvn clean package -DskipTests -q

    if [ ! -f "$BUILD_DIR/$MAIN_JAR" ]; then
        print_error "Build failed: $MAIN_JAR not found"
        exit 1
    fi

    # Stage shaded JAR for jpackage (avoid bundling all build artifacts)
    mkdir -p "$STAGING_DIR"
    cp "$BUILD_DIR/$MAIN_JAR" "$STAGING_DIR/"

    print_success "Application built successfully"
}

# Create dist directory
prepare_dist() {
    print_header "Preparing Distribution Directory"

    rm -rf "$DIST_DIR"
    mkdir -p "$DIST_DIR"

    print_success "Distribution directory ready: $DIST_DIR"
}

# Create default icon if not exists
create_default_icon() {
    if [ ! -f "$ICON_PATH" ]; then
        print_warning "Icon not found, creating placeholder..."
        mkdir -p "$(dirname "$ICON_PATH")"

        # Create a simple SVG and convert to PNG if ImageMagick is available
        if command -v convert &> /dev/null; then
            cat > "/tmp/mta-icon.svg" << 'EOF'
<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 256 256">
  <defs>
    <linearGradient id="grad" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" style="stop-color:#1a73e8;stop-opacity:1" />
      <stop offset="100%" style="stop-color:#4285f4;stop-opacity:1" />
    </linearGradient>
  </defs>
  <rect width="256" height="256" rx="40" fill="url(#grad)"/>
  <text x="128" y="160" font-family="Arial, sans-serif" font-size="120" font-weight="bold" fill="white" text-anchor="middle">M</text>
</svg>
EOF
            convert -background none "/tmp/mta-icon.svg" -resize 256x256 "$ICON_PATH"
            rm "/tmp/mta-icon.svg"
            print_success "Icon created"
        else
            print_warning "ImageMagick not found, skipping icon creation"
        fi
    fi
}

# Build DEB package
build_deb() {
    print_header "Building DEB Package"

    if ! command -v dpkg &> /dev/null; then
        print_warning "dpkg not found, skipping DEB build"
        return
    fi

    local JPACKAGE_ARGS=(
        --type deb
        --input "$STAGING_DIR"
        --dest "$DIST_DIR"
        --name "mta-control-center"
        --app-version "$APP_VERSION"
        --vendor "Agency"
        --description "Enterprise Control Panel for Email Infrastructure Management"
        --copyright "Copyright 2024 Agency"
        --main-jar "$MAIN_JAR"
        --main-class "com.agency.mtacontrol.Launcher"
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m"
        --linux-package-name "mta-control-center"
        --linux-deb-maintainer "support@agency.com"
        --linux-menu-group "Office;Network"
        --linux-shortcut
    )

    if [ -f "$ICON_PATH" ]; then
        JPACKAGE_ARGS+=(--icon "$ICON_PATH")
    fi

    jpackage "${JPACKAGE_ARGS[@]}"

    print_success "DEB package created"
}

# Build RPM package
build_rpm() {
    print_header "Building RPM Package"

    if ! command -v rpmbuild &> /dev/null; then
        print_warning "rpmbuild not found, skipping RPM build"
        return
    fi

    local JPACKAGE_ARGS=(
        --type rpm
        --input "$STAGING_DIR"
        --dest "$DIST_DIR"
        --name "mta-control-center"
        --app-version "$APP_VERSION"
        --vendor "Agency"
        --description "Enterprise Control Panel for Email Infrastructure Management"
        --copyright "Copyright 2024 Agency"
        --main-jar "$MAIN_JAR"
        --main-class "com.agency.mtacontrol.Launcher"
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m"
        --linux-package-name "mta-control-center"
        --linux-menu-group "Office;Network"
        --linux-shortcut
    )

    if [ -f "$ICON_PATH" ]; then
        JPACKAGE_ARGS+=(--icon "$ICON_PATH")
    fi

    jpackage "${JPACKAGE_ARGS[@]}"

    print_success "RPM package created"
}

# Build app-image (portable)
build_app_image() {
    print_header "Building Portable App Image"

    local JPACKAGE_ARGS=(
        --type app-image
        --input "$STAGING_DIR"
        --dest "$DIST_DIR"
        --name "MTA-Control-Center"
        --app-version "$APP_VERSION"
        --vendor "Agency"
        --description "Enterprise Control Panel for Email Infrastructure Management"
        --main-jar "$MAIN_JAR"
        --main-class "com.agency.mtacontrol.Launcher"
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m"
    )

    if [ -f "$ICON_PATH" ]; then
        JPACKAGE_ARGS+=(--icon "$ICON_PATH")
    fi

    jpackage "${JPACKAGE_ARGS[@]}"

    # Create tarball
    cd "$DIST_DIR"
    tar -czvf "MTA-Control-Center-${APP_VERSION}-linux.tar.gz" "MTA-Control-Center"

    print_success "App image and tarball created"
}

# Main execution
main() {
    echo ""
    echo -e "${BLUE}╔══════════════════════════════════════════════════╗${NC}"
    echo -e "${BLUE}║     MTA Control Center - Linux Build Script      ║${NC}"
    echo -e "${BLUE}╚══════════════════════════════════════════════════╝${NC}"
    echo ""

    check_java
    build_app
    prepare_dist
    create_default_icon

    # Build all package types
    build_app_image
    build_deb
    build_rpm

    print_header "Build Complete!"
    echo ""
    echo "Packages created in: $DIST_DIR"
    echo ""
    ls -la "$DIST_DIR"
    echo ""
}

# Run main
main "$@"
