#!/bin/bash
# ============================================================
# Build Portable ZIP for Team Members
# Bundles the app + JRE + vault data into a ready-to-use ZIP
# ============================================================

set -e

APP_NAME="MTA Control Center"
APP_VERSION="2.1.1"
PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
TARGET_DIR="${PROJECT_DIR}/target"
PORTABLE_DIR="${TARGET_DIR}/portable-win/${APP_NAME}"
VAULT_SOURCE="${HOME}/.config/mta-control-center"
SHADED_JAR="${TARGET_DIR}/mta-control-center-${APP_VERSION}-shaded.jar"
WIN_JRE_DIR="${TARGET_DIR}/win-jre/jre"
INSTALLER_DIR="${TARGET_DIR}/installer"

# Colors
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m'

info()  { echo -e "${GREEN}[INFO]${NC} $1"; }
warn()  { echo -e "${YELLOW}[WARN]${NC} $1"; }
error() { echo -e "${RED}[ERROR]${NC} $1"; exit 1; }

# --- Parse arguments ---
BUILD_JAR=false
PLATFORM="windows"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --rebuild)  BUILD_JAR=true; shift ;;
        --linux)    PLATFORM="linux"; shift ;;
        --windows)  PLATFORM="windows"; shift ;;
        --all)      PLATFORM="all"; shift ;;
        --help|-h)
            echo "Usage: $0 [OPTIONS]"
            echo ""
            echo "Options:"
            echo "  --rebuild    Rebuild the shaded JAR before packaging"
            echo "  --windows    Build Windows portable ZIP (default)"
            echo "  --linux      Build Linux portable ZIP"
            echo "  --all        Build both Windows and Linux ZIPs"
            echo "  --help       Show this help"
            exit 0
            ;;
        *) error "Unknown option: $1" ;;
    esac
done

# --- Check vault data (optional) ---
HAS_VAULT=false
if [ -f "${VAULT_SOURCE}/vault.enc" ] && [ -f "${VAULT_SOURCE}/users.enc" ]; then
    HAS_VAULT=true
    info "Vault data found — will bundle into portable ZIP"
else
    warn "No vault data found at ${VAULT_SOURCE}. Building portable ZIP without vault data."
    warn "Users will need to set up the vault on first run."
fi

# --- Rebuild JAR if requested ---
if [ "$BUILD_JAR" = true ] || [ ! -f "$SHADED_JAR" ]; then
    info "Building shaded JAR..."
    mvn -f "${PROJECT_DIR}/pom.xml" clean package -DskipTests -q
    info "JAR built successfully."
fi

# --- Verify shaded JAR exists ---
[ -f "$SHADED_JAR" ] || error "Shaded JAR not found at ${SHADED_JAR}. Run with --rebuild."

# --- Build function ---
build_portable() {
    local platform="$1"
    local portable_dir="${TARGET_DIR}/portable-${platform}/${APP_NAME}"
    local arch="x64"

    info "Building ${platform} portable ZIP..."

    # Clean previous build
    rm -rf "${TARGET_DIR}/portable-${platform}"
    mkdir -p "${portable_dir}/data"

    # Copy shaded JAR
    cp "$SHADED_JAR" "${portable_dir}/"
    info "  Copied shaded JAR"

    # Copy icon
    if [ "$platform" = "windows" ]; then
        cp "${PROJECT_DIR}/src/main/resources/icons/app-icon.ico" "${portable_dir}/"
    else
        cp "${PROJECT_DIR}/src/main/resources/icons/app-icon.png" "${portable_dir}/"
    fi

    # Bundle JRE
    if [ "$platform" = "windows" ]; then
        if [ ! -d "$WIN_JRE_DIR" ]; then
            info "  Downloading Windows JRE..."
            mkdir -p "${TARGET_DIR}/win-jre"
            curl -L -o "${TARGET_DIR}/win-jre/jre.zip" \
                "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse" 2>/dev/null
            cd "${TARGET_DIR}/win-jre" && unzip -q jre.zip
            mv jdk-*-jre jre 2>/dev/null || true
            rm -f jre.zip
            cd "$PROJECT_DIR"
        fi
        cp -r "$WIN_JRE_DIR" "${portable_dir}/jre"
        info "  Bundled Windows JRE"
    else
        # For Linux, use the local JRE
        local linux_jre="${TARGET_DIR}/linux-jre/jre"
        if [ ! -d "$linux_jre" ]; then
            info "  Downloading Linux JRE..."
            mkdir -p "${TARGET_DIR}/linux-jre"
            curl -L -o "${TARGET_DIR}/linux-jre/jre.tar.gz" \
                "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jre/hotspot/normal/eclipse" 2>/dev/null
            cd "${TARGET_DIR}/linux-jre" && tar xzf jre.tar.gz
            mv jdk-*-jre jre 2>/dev/null || true
            rm -f jre.tar.gz
            cd "$PROJECT_DIR"
        fi
        cp -r "$linux_jre" "${portable_dir}/jre"
        info "  Bundled Linux JRE"
    fi

    # Create launcher
    if [ "$platform" = "windows" ]; then
        cat > "${portable_dir}/Start MTA Control Center.bat" << 'BATCH'
@echo off
start "" "%~dp0jre\bin\javaw.exe" --add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar "%~dp0mta-control-center-1.1.0-shaded.jar"
BATCH
    else
        cat > "${portable_dir}/start.sh" << 'SHELL'
#!/bin/bash
DIR="$(cd "$(dirname "$0")" && pwd)"
"${DIR}/jre/bin/java" --add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar "${DIR}/mta-control-center-1.1.0-shaded.jar" &
SHELL
        chmod +x "${portable_dir}/start.sh"
    fi
    info "  Created launcher"

    # Create portable marker
    touch "${portable_dir}/portable.marker"

    # Copy vault data if available
    if [ "$HAS_VAULT" = true ]; then
        cp "${VAULT_SOURCE}/vault.enc" "${portable_dir}/data/"
        cp "${VAULT_SOURCE}/users.enc" "${portable_dir}/data/"
        [ -f "${VAULT_SOURCE}/master.key.enc" ] && cp "${VAULT_SOURCE}/master.key.enc" "${portable_dir}/data/"
        [ -f "${VAULT_SOURCE}/public.key" ] && cp "${VAULT_SOURCE}/public.key" "${portable_dir}/data/"
        [ -f "${VAULT_SOURCE}/master.pwd.enc" ] && cp "${VAULT_SOURCE}/master.pwd.enc" "${portable_dir}/data/"
        info "  Bundled vault data"
    else
        info "  Skipped vault data (not found)"
    fi

    # Create ZIP
    mkdir -p "$INSTALLER_DIR"
    local zip_name="MTA-Control-Center-${APP_VERSION}-portable-${platform}-${arch}.zip"
    rm -f "${INSTALLER_DIR}/${zip_name}"
    cd "${TARGET_DIR}/portable-${platform}"
    zip -r -q "${INSTALLER_DIR}/${zip_name}" "${APP_NAME}"
    cd "$PROJECT_DIR"

    local size
    size=$(du -h "${INSTALLER_DIR}/${zip_name}" | cut -f1)
    info "  Built: ${zip_name} (${size})"
    echo ""
}

# --- Build ---
echo ""
echo "========================================"
echo "  ${APP_NAME} - Portable ZIP Builder"
echo "  Version ${APP_VERSION}"
echo "========================================"
echo ""

if [ "$PLATFORM" = "all" ]; then
    build_portable "windows"
    build_portable "linux"
elif [ "$PLATFORM" = "windows" ]; then
    build_portable "windows"
else
    build_portable "linux"
fi

info "All done! ZIPs are in: ${INSTALLER_DIR}/"
echo ""
ls -lh "${INSTALLER_DIR}"/*portable* 2>/dev/null
echo ""
info "Share the ZIP with your team. They unzip and run the launcher."
