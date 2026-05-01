#!/usr/bin/env bash
#
# MTA Control Center — Unified Cross-Platform Installer Builder
# Builds native installers for Linux (DEB/RPM), Windows (MSI/EXE), macOS (DMG/PKG)
#
# Usage:
#   ./build-all-installers.sh [OPTIONS]
#
# Options:
#   --all          Build all installer types for the current OS
#   --deb          Build Linux DEB package
#   --rpm          Build Linux RPM package
#   --msi          Build Windows MSI installer
#   --exe          Build Windows EXE installer
#   --dmg          Build macOS DMG disk image
#   --pkg          Build macOS PKG installer
#   --app-image    Build portable app-image (no installer)
#   --portable-zip Build portable app-image and zip it into a single archive
#   --jar-only     Build shaded JAR only (no native packaging)
#   --clean        Clean build artifacts before building
#   --skip-tests   Skip running tests (default: tests skipped)
#   --run-tests    Run tests before building
#   --help         Show this help message
#
set -euo pipefail

# ============================================================
# Configuration (from pom.xml)
# ============================================================
APP_NAME="MTA Control Center"
APP_VERSION="2.1.0"
APP_VENDOR="Agency"
APP_IDENTIFIER="com.agency.mtacontrol"
MAIN_CLASS="com.agency.mtacontrol.Launcher"
SHADED_JAR="mta-control-center-${APP_VERSION}-shaded.jar"

# Directories
PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
TARGET_DIR="${PROJECT_DIR}/target"
STAGING_DIR="${TARGET_DIR}/staging"
INSTALLER_DIR="${TARGET_DIR}/installer"
ICONS_DIR="${PROJECT_DIR}/src/main/resources/icons"

# ============================================================
# Colors & Output
# ============================================================
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
BOLD='\033[1m'
NC='\033[0m'

print_header()  { echo -e "\n${BLUE}${BOLD}=== $1 ===${NC}"; }
print_success() { echo -e "${GREEN}[OK]${NC} $1"; }
print_warn()    { echo -e "${YELLOW}[WARN]${NC} $1"; }
print_error()   { echo -e "${RED}[ERROR]${NC} $1"; }
print_info()    { echo -e "${CYAN}[INFO]${NC} $1"; }
print_step()    { echo -e "${BOLD}  -> $1${NC}"; }

# ============================================================
# OS Detection
# ============================================================
detect_os() {
    case "$(uname -s)" in
        Linux*)   echo "linux";;
        Darwin*)  echo "macos";;
        CYGWIN*|MINGW*|MSYS*) echo "windows";;
        *)        echo "unknown";;
    esac
}

# ============================================================
# Prerequisite Checks
# ============================================================
check_java() {
    print_step "Checking Java..."
    if ! command -v java &>/dev/null; then
        print_error "Java not found. Install JDK 21+ from https://adoptium.net"
        exit 1
    fi
    JAVA_VER=$(java -version 2>&1 | head -1 | awk -F '"' '{print $2}' | cut -d. -f1)
    if [ "$JAVA_VER" -lt 21 ] 2>/dev/null; then
        print_error "Java 21+ required. Found: Java $JAVA_VER"
        exit 1
    fi
    print_success "Java $JAVA_VER detected"
}

check_maven() {
    print_step "Checking Maven..."
    if ! command -v mvn &>/dev/null; then
        print_error "Maven not found. Install from https://maven.apache.org"
        exit 1
    fi
    MVN_VER=$(mvn --version 2>&1 | head -1 | awk '{print $3}')
    print_success "Maven $MVN_VER detected"
}

check_jpackage() {
    print_step "Checking jpackage..."
    if ! command -v jpackage &>/dev/null; then
        # Try JAVA_HOME
        if [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/jpackage" ]; then
            JPACKAGE="${JAVA_HOME}/bin/jpackage"
        else
            print_error "jpackage not found. Ensure JDK 21+ is installed (not JRE)"
            exit 1
        fi
    else
        JPACKAGE="jpackage"
    fi
    print_success "jpackage available"
}

check_linux_deps() {
    local missing=()
    if [ "$1" = "deb" ]; then
        command -v dpkg &>/dev/null || missing+=("dpkg")
        command -v fakeroot &>/dev/null || missing+=("fakeroot")
    elif [ "$1" = "rpm" ]; then
        command -v rpmbuild &>/dev/null || missing+=("rpm-build")
    fi
    if [ ${#missing[@]} -gt 0 ]; then
        print_error "Missing dependencies: ${missing[*]}"
        print_info "Install with: sudo apt install ${missing[*]}  (or dnf/yum)"
        exit 1
    fi
}

check_icons() {
    print_step "Checking icon assets..."
    case "$OS" in
        linux)
            if [ ! -f "${ICONS_DIR}/app-icon.png" ]; then
                print_error "Missing: ${ICONS_DIR}/app-icon.png"
                exit 1
            fi
            print_success "Linux icon (PNG) found"
            ;;
        windows)
            if [ ! -f "${ICONS_DIR}/app-icon.ico" ]; then
                print_error "Missing: ${ICONS_DIR}/app-icon.ico"
                exit 1
            fi
            print_success "Windows icon (ICO) found"
            ;;
        macos)
            if [ ! -f "${ICONS_DIR}/app-icon.icns" ]; then
                print_warn "Missing ICNS icon — will generate from PNG"
                generate_icns
            else
                print_success "macOS icon (ICNS) found"
            fi
            ;;
    esac
}

generate_icns() {
    local png="${ICONS_DIR}/app-icon-512.png"
    if [ ! -f "$png" ]; then
        png="${ICONS_DIR}/app-icon-256.png"
    fi
    if [ ! -f "$png" ]; then
        png="${ICONS_DIR}/app-icon.png"
    fi
    if [ ! -f "$png" ]; then
        print_error "No PNG source found for ICNS generation"
        exit 1
    fi

    print_step "Generating ICNS from ${png}..."
    local iconset_dir="${TARGET_DIR}/AppIcon.iconset"
    mkdir -p "$iconset_dir"

    # Generate required sizes using sips
    for size in 16 32 64 128 256 512; do
        sips -z $size $size "$png" --out "${iconset_dir}/icon_${size}x${size}.png" 2>/dev/null
    done
    # Retina versions
    for size in 32 64 256 512; do
        half=$((size / 2))
        sips -z $size $size "$png" --out "${iconset_dir}/icon_${half}x${half}@2x.png" 2>/dev/null
    done

    iconutil -c icns "$iconset_dir" -o "${ICONS_DIR}/app-icon.icns"
    rm -rf "$iconset_dir"
    print_success "Generated app-icon.icns"
}

# ============================================================
# Build Steps
# ============================================================
build_jar() {
    print_header "Building Shaded JAR"
    local test_flag="-DskipTests"
    if [ "${RUN_TESTS}" = "true" ]; then
        test_flag=""
        print_info "Tests enabled"
    fi

    if [ "${DO_CLEAN}" = "true" ]; then
        print_step "Cleaning previous build..."
        mvn clean $test_flag -q
    fi

    print_step "Compiling and packaging..."
    mvn package ${test_flag} -q 2>&1 | tail -5

    if [ ! -f "${TARGET_DIR}/${SHADED_JAR}" ]; then
        print_error "Shaded JAR not found at ${TARGET_DIR}/${SHADED_JAR}"
        exit 1
    fi
    print_success "Built: ${SHADED_JAR}"
}

stage_jar() {
    print_step "Staging JAR for jpackage..."
    mkdir -p "$STAGING_DIR"
    cp "${TARGET_DIR}/${SHADED_JAR}" "$STAGING_DIR/"
    print_success "Staged to ${STAGING_DIR}/"
}

# Common jpackage arguments
jpackage_common_args() {
    echo \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
}

build_linux_deb() {
    print_header "Building Linux DEB Package"
    check_linux_deps "deb"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type deb \
        --icon "${ICONS_DIR}/app-icon.png" \
        --linux-shortcut \
        --linux-menu-group "Development" \
        --linux-package-name "mta-control-center" \
        --linux-deb-maintainer "support@agency.com" \
        --linux-app-category "Development"

    print_success "DEB package built in ${INSTALLER_DIR}/"
}

build_linux_rpm() {
    print_header "Building Linux RPM Package"
    check_linux_deps "rpm"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type rpm \
        --icon "${ICONS_DIR}/app-icon.png" \
        --linux-shortcut \
        --linux-menu-group "Development" \
        --linux-package-name "mta-control-center" \
        --linux-app-category "Development"

    print_success "RPM package built in ${INSTALLER_DIR}/"
}

build_windows_msi() {
    print_header "Building Windows MSI Installer"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type msi \
        --icon "${ICONS_DIR}/app-icon.ico" \
        --win-dir-chooser \
        --win-menu \
        --win-shortcut \
        --win-menu-group "${APP_NAME}" \
        --win-per-user-install

    print_success "MSI installer built in ${INSTALLER_DIR}/"
}

build_windows_exe() {
    print_header "Building Windows EXE Installer"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type exe \
        --icon "${ICONS_DIR}/app-icon.ico" \
        --win-dir-chooser \
        --win-menu \
        --win-shortcut \
        --win-menu-group "${APP_NAME}"

    print_success "EXE installer built in ${INSTALLER_DIR}/"
}

build_macos_dmg() {
    print_header "Building macOS DMG"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type dmg \
        --icon "${ICONS_DIR}/app-icon.icns" \
        --mac-package-identifier "${APP_IDENTIFIER}" \
        --mac-package-name "${APP_NAME}"

    print_success "DMG built in ${INSTALLER_DIR}/"
}

build_macos_pkg() {
    print_header "Building macOS PKG"
    mkdir -p "$INSTALLER_DIR"

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type pkg \
        --icon "${ICONS_DIR}/app-icon.icns" \
        --mac-package-identifier "${APP_IDENTIFIER}" \
        --mac-package-name "${APP_NAME}"

    print_success "PKG built in ${INSTALLER_DIR}/"
}

build_app_image() {
    print_header "Building Portable App-Image"
    mkdir -p "$INSTALLER_DIR"

    local icon_arg=""
    case "$OS" in
        linux)  icon_arg="--icon ${ICONS_DIR}/app-icon.png";;
        windows) icon_arg="--icon ${ICONS_DIR}/app-icon.ico";;
        macos)  icon_arg="--icon ${ICONS_DIR}/app-icon.icns";;
    esac

    $JPACKAGE \
        --name "${APP_NAME}" \
        --app-version "${APP_VERSION}" \
        --vendor "${APP_VENDOR}" \
        --description "Enterprise Control Panel for Email Infrastructure Management" \
        --copyright "Copyright 2024 ${APP_VENDOR}" \
        --main-class "${MAIN_CLASS}" \
        --main-jar "${SHADED_JAR}" \
        --input "${STAGING_DIR}" \
        --dest "${INSTALLER_DIR}" \
        --java-options "-Xms64m" \
        --java-options "-Xmx512m" \
        --java-options "-XX:+UseG1GC" \
        --java-options "-XX:MaxGCPauseMillis=100" \
        --java-options "-XX:+UseStringDeduplication" \
        --java-options "-XX:MaxMetaspaceSize=128m" \
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED" \
        --type app-image \
        $icon_arg

    print_success "App-image built in ${INSTALLER_DIR}/"
}

build_portable_zip() {
    print_header "Building Portable ZIP"

    # Build app-image first if not already present
    local app_image_dir="${INSTALLER_DIR}/${APP_NAME}"
    if [ ! -d "$app_image_dir" ]; then
        build_app_image
    fi

    if [ ! -d "$app_image_dir" ]; then
        print_error "App-image not found at ${app_image_dir}"
        exit 1
    fi

    # Determine zip filename
    local os_tag
    case "$OS" in
        linux)   os_tag="linux";;
        windows) os_tag="windows";;
        macos)   os_tag="macos";;
        *)       os_tag="unknown";;
    esac
    local zip_name="MTA-Control-Center-${APP_VERSION}-portable-${os_tag}-${ARCH}.zip"

    print_step "Compressing app-image to ${zip_name}..."
    (cd "${INSTALLER_DIR}" && zip -r -q "${zip_name}" "${APP_NAME}")

    if [ -f "${INSTALLER_DIR}/${zip_name}" ]; then
        local zip_size
        zip_size=$(du -h "${INSTALLER_DIR}/${zip_name}" 2>/dev/null | cut -f1)
        print_success "Portable ZIP created: ${zip_name} (${zip_size})"
    else
        print_error "Failed to create portable ZIP"
        exit 1
    fi
}

# ============================================================
# Summary
# ============================================================
print_summary() {
    print_header "Build Complete"
    echo ""
    echo -e "${BOLD}  App:${NC}     ${APP_NAME} v${APP_VERSION}"
    echo -e "${BOLD}  OS:${NC}      ${OS} (${ARCH})"
    echo ""

    if [ -d "$INSTALLER_DIR" ]; then
        echo -e "${BOLD}  Output files:${NC}"
        for f in "${INSTALLER_DIR}"/*; do
            if [ -f "$f" ]; then
                local size
                size=$(du -h "$f" 2>/dev/null | cut -f1)
                echo -e "    ${GREEN}${size}${NC}  $(basename "$f")"
            elif [ -d "$f" ]; then
                echo -e "    ${CYAN}[dir]${NC}  $(basename "$f")/"
            fi
        done
    fi

    if [ -f "${TARGET_DIR}/${SHADED_JAR}" ]; then
        local jar_size
        jar_size=$(du -h "${TARGET_DIR}/${SHADED_JAR}" 2>/dev/null | cut -f1)
        echo -e "\n  ${BOLD}Shaded JAR:${NC} ${jar_size}  ${TARGET_DIR}/${SHADED_JAR}"
    fi

    echo ""
    echo -e "${GREEN}${BOLD}  Done!${NC}"
    echo ""
}

# ============================================================
# Usage
# ============================================================
show_usage() {
    echo ""
    echo -e "${BOLD}MTA Control Center — Installer Builder${NC}"
    echo ""
    echo "Usage: $0 [OPTIONS]"
    echo ""
    echo "Package Options:"
    echo "  --all          Build all installer types for current OS"
    echo "  --deb          Build Linux DEB package"
    echo "  --rpm          Build Linux RPM package"
    echo "  --msi          Build Windows MSI installer"
    echo "  --exe          Build Windows EXE installer"
    echo "  --dmg          Build macOS DMG disk image"
    echo "  --pkg          Build macOS PKG installer"
    echo "  --app-image    Build portable app-image (directory)"
    echo "  --portable-zip Build portable app-image as ZIP archive"
    echo "  --jar-only     Build shaded JAR only"
    echo ""
    echo "Build Options:"
    echo "  --clean        Clean before building"
    echo "  --run-tests    Run tests before building"
    echo "  --help         Show this message"
    echo ""
    echo "Examples:"
    echo "  $0 --all                  Build all for current OS"
    echo "  $0 --deb --rpm            Build DEB + RPM"
    echo "  $0 --jar-only             Build JAR only"
    echo "  $0 --clean --all          Clean + build all"
    echo ""
}

# ============================================================
# Main
# ============================================================
main() {
    OS=$(detect_os)
    ARCH="$(uname -m)"
    JPACKAGE="jpackage"
    DO_CLEAN="false"
    RUN_TESTS="false"
    JAR_ONLY="false"
    BUILD_ALL="false"
    BUILD_DEB="false"
    BUILD_RPM="false"
    BUILD_MSI="false"
    BUILD_EXE="false"
    BUILD_DMG="false"
    BUILD_PKG="false"
    BUILD_APP_IMAGE="false"
    BUILD_PORTABLE_ZIP="false"

    # Parse arguments
    if [ $# -eq 0 ]; then
        show_usage
        exit 0
    fi

    while [ $# -gt 0 ]; do
        case "$1" in
            --all)       BUILD_ALL="true";;
            --deb)       BUILD_DEB="true";;
            --rpm)       BUILD_RPM="true";;
            --msi)       BUILD_MSI="true";;
            --exe)       BUILD_EXE="true";;
            --dmg)       BUILD_DMG="true";;
            --pkg)       BUILD_PKG="true";;
            --app-image) BUILD_APP_IMAGE="true";;
            --portable-zip) BUILD_PORTABLE_ZIP="true";;
            --jar-only)  JAR_ONLY="true";;
            --clean)     DO_CLEAN="true";;
            --run-tests) RUN_TESTS="true";;
            --help|-h)   show_usage; exit 0;;
            *)           print_error "Unknown option: $1"; show_usage; exit 1;;
        esac
        shift
    done

    # Expand --all to OS-specific targets
    if [ "$BUILD_ALL" = "true" ]; then
        case "$OS" in
            linux)
                BUILD_DEB="true"
                BUILD_RPM="true"
                BUILD_PORTABLE_ZIP="true"
                ;;
            windows)
                BUILD_MSI="true"
                BUILD_EXE="true"
                BUILD_PORTABLE_ZIP="true"
                ;;
            macos)
                BUILD_DMG="true"
                BUILD_PKG="true"
                BUILD_PORTABLE_ZIP="true"
                ;;
            *)
                print_error "Unknown OS: ${OS}. Cannot determine build targets."
                exit 1
                ;;
        esac
    fi

    # Validate OS-target compatibility
    if [ "$OS" = "linux" ] && { [ "$BUILD_MSI" = "true" ] || [ "$BUILD_EXE" = "true" ]; }; then
        print_error "Cannot build Windows installers on Linux. Use GitHub Actions CI/CD or build on Windows."
        exit 1
    fi
    if [ "$OS" = "linux" ] && { [ "$BUILD_DMG" = "true" ] || [ "$BUILD_PKG" = "true" ]; }; then
        print_error "Cannot build macOS installers on Linux. Use GitHub Actions CI/CD or build on macOS."
        exit 1
    fi

    # Banner
    echo ""
    echo -e "${BLUE}${BOLD}╔══════════════════════════════════════════════════╗${NC}"
    echo -e "${BLUE}${BOLD}║       MTA Control Center — Installer Builder     ║${NC}"
    echo -e "${BLUE}${BOLD}║       v${APP_VERSION}  |  Platform: ${OS} (${ARCH})          ║${NC}"
    echo -e "${BLUE}${BOLD}╚══════════════════════════════════════════════════╝${NC}"

    # Prerequisites
    print_header "Checking Prerequisites"
    check_java
    check_maven
    if [ "$JAR_ONLY" != "true" ]; then
        check_jpackage
        check_icons
    fi

    # Build JAR
    build_jar
    if [ "$JAR_ONLY" = "true" ]; then
        print_summary
        exit 0
    fi

    # Stage
    stage_jar

    # Build requested targets
    [ "$BUILD_DEB" = "true" ]       && build_linux_deb
    [ "$BUILD_RPM" = "true" ]       && build_linux_rpm
    [ "$BUILD_MSI" = "true" ]       && build_windows_msi
    [ "$BUILD_EXE" = "true" ]       && build_windows_exe
    [ "$BUILD_DMG" = "true" ]       && build_macos_dmg
    [ "$BUILD_PKG" = "true" ]       && build_macos_pkg
    [ "$BUILD_APP_IMAGE" = "true" ] && build_app_image
    [ "$BUILD_PORTABLE_ZIP" = "true" ] && build_portable_zip

    print_summary
}

main "$@"
