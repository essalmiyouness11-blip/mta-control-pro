#!/bin/bash

#===============================================================================
# MTA Control Center - Installer Build Script
# Creates native installers for Linux, Windows, and macOS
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
APP_VERSION="1.1.0"

echo -e "${BLUE}╔═══════════════════════════════════════════════════════════════╗${NC}"
echo -e "${BLUE}║          MTA Control Center - Installer Builder               ║${NC}"
echo -e "${BLUE}║                    Version: ${APP_VERSION}                         ║${NC}"
echo -e "${BLUE}╚═══════════════════════════════════════════════════════════════╝${NC}"
echo ""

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
    ICON_FILE="$ICON_DIR/app-icon.png"

    if [ ! -f "$ICON_FILE" ]; then
        echo -e "${YELLOW}Creating application icon...${NC}"
        mkdir -p "$ICON_DIR"

        # Create a simple icon using ImageMagick if available
        if command -v convert &> /dev/null; then
            convert -size 256x256 xc:'#1a1a2e' \
                -fill '#4fc3f7' -draw "roundrectangle 20,20 236,236 30,30" \
                -fill 'white' -font DejaVu-Sans-Bold -pointsize 100 \
                -gravity center -annotate +0+0 "MTA" \
                "$ICON_FILE"
            echo -e "${GREEN}✓ Icon created${NC}"
        else
            echo -e "${YELLOW}ImageMagick not found. Using placeholder icon.${NC}"
            # Create a minimal valid PNG (1x1 blue pixel) as placeholder
            printf '\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x01\x00\x00\x00\x01\x00\x08\x02\x00\x00\x00\xd3\x10?1\x00\x00\x00\x0cIDATx\x9cc\xf8\x0f\x00\x00\x01\x01\x00\x05\x18\xd8N\x00\x00\x00\x00IEND\xaeB`\x82' > "$ICON_FILE"
        fi
    else
        echo -e "${GREEN}✓ Icon already exists${NC}"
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

# Function to build Linux DEB package
build_linux_deb() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building Linux DEB package...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

    # Check for dpkg
    if ! command -v dpkg &> /dev/null; then
        echo -e "${YELLOW}Warning: dpkg not found. Cannot build DEB package on this system.${NC}"
        return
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
        --type deb \
        --icon src/main/resources/icons/app-icon.png \
        --linux-shortcut \
        --linux-menu-group "Development" \
        --linux-package-name "mta-control-center" \
        --linux-app-category "Development" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    echo -e "${GREEN}✓ Linux DEB package created in target/installer/${NC}"
}

# Function to build Linux RPM package
build_linux_rpm() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building Linux RPM package...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

    # Check for rpm
    if ! command -v rpm &> /dev/null && ! command -v rpmbuild &> /dev/null; then
        echo -e "${YELLOW}Warning: rpm/rpmbuild not found. Cannot build RPM package on this system.${NC}"
        return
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
        --type rpm \
        --icon src/main/resources/icons/app-icon.png \
        --linux-shortcut \
        --linux-menu-group "Development" \
        --linux-package-name "mta-control-center" \
        --linux-app-category "Development" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    echo -e "${GREEN}✓ Linux RPM package created in target/installer/${NC}"
}

# Function to build app image (cross-platform)
build_app_image() {
    echo ""
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"
    echo -e "${BLUE}Building application image (portable)...${NC}"
    echo -e "${BLUE}═══════════════════════════════════════════════════════════════${NC}"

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
        --type app-image \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    echo -e "${GREEN}✓ Application image created in target/installer/${NC}"
}

# Function to show usage
show_usage() {
    echo "Usage: $0 [options]"
    echo ""
    echo "Options:"
    echo "  --all           Build all available packages for current OS"
    echo "  --deb           Build Linux DEB package"
    echo "  --rpm           Build Linux RPM package"
    echo "  --app-image     Build portable application image"
    echo "  --jar-only      Build only the shaded JAR"
    echo "  --help          Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0 --all        Build all packages"
    echo "  $0 --deb        Build only DEB package"
    echo ""
}

# Main execution
main() {
    # Parse arguments
    BUILD_ALL=false
    BUILD_DEB=false
    BUILD_RPM=false
    BUILD_APP_IMAGE=false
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
            --deb)
                BUILD_DEB=true
                shift
                ;;
            --rpm)
                BUILD_RPM=true
                shift
                ;;
            --app-image)
                BUILD_APP_IMAGE=true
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
        build_app_image
        build_linux_deb
        # build_linux_rpm  # Uncomment if rpmbuild is available
    else
        if [ "$BUILD_DEB" = true ]; then
            build_linux_deb
        fi
        if [ "$BUILD_RPM" = true ]; then
            build_linux_rpm
        fi
        if [ "$BUILD_APP_IMAGE" = true ]; then
            build_app_image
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
    echo -e "${YELLOW}To install on Ubuntu/Debian:${NC}"
    echo "  sudo dpkg -i target/installer/mta-control-center_*.deb"
    echo ""
    echo -e "${YELLOW}To run the portable version:${NC}"
    echo "  ./target/installer/MTA\\ Control\\ Center/bin/MTA\\ Control\\ Center"
    echo ""
}

main "$@"
