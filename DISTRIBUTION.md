# MTA Control Center — Distribution & Signing Guide

## Table of Contents

- [System Requirements (Target Laptops)](#system-requirements-target-laptops)
- [Building Installers](#building-installers)
- [Platform-Specific Installation](#platform-specific-installation)
- [Code Signing](#code-signing)
- [Distribution Methods](#distribution-methods)
- [Troubleshooting](#troubleshooting)

---

## System Requirements (Target Laptops)

| Requirement       | Windows           | macOS             | Linux             |
|-------------------|-------------------|-------------------|-------------------|
| Java installed?   | No (bundled)      | No (bundled)      | No (bundled)      |
| OS version        | Windows 10+       | macOS 11+         | Ubuntu 20.04+ / RHEL 8+ |
| Architecture      | x86_64 / ARM64    | x86_64 / ARM64    | x86_64             |
| RAM               | 4 GB minimum      | 4 GB minimum      | 4 GB minimum       |
| Disk space        | ~200 MB           | ~200 MB           | ~200 MB            |
| Display           | 1280x720+         | 1280x720+         | 1280x720+          |
| Admin/root needed | Yes (for install)  | No (drag to Apps)  | Yes (dpkg/rpm)     |
| Internet required | No                | No                | No                 |
| GPU               | Not required      | Not required      | Not required       |

**Important:** The installer bundles a complete Java runtime (JRE 21) via jpackage. Users do NOT need to install Java separately.

---

## Building Installers

### Prerequisites (Build Machine Only)

| Tool     | Version  | Purpose                           |
|----------|----------|-----------------------------------|
| JDK      | 21+      | Compile + jpackage (bundled tool) |
| Maven    | 3.8+     | Build automation                  |
| jpackage | (in JDK) | Native installer creation         |

**Additional per-platform:**
- **Linux DEB:** `fakeroot`, `dpkg` → `sudo apt install fakeroot`
- **Linux RPM:** `rpm-build` → `sudo apt install rpm` or `sudo dnf install rpm-build`
- **Windows MSI:** WiX Toolset 3.x → https://wixtoolset.org (auto-detected by jpackage)
- **macOS:** Xcode Command Line Tools → `xcode-select --install`

### Build Commands

```bash
# Build for current OS (all formats)
./build-all-installers.sh --all

# Build specific format
./build-all-installers.sh --deb          # Linux DEB
./build-all-installers.sh --rpm          # Linux RPM
./build-all-installers.sh --msi          # Windows MSI
./build-all-installers.sh --exe          # Windows EXE
./build-all-installers.sh --dmg          # macOS DMG
./build-all-installers.sh --pkg          # macOS PKG
./build-all-installers.sh --app-image    # Portable (any OS)

# Build JAR only (for testing)
./build-all-installers.sh --jar-only

# Clean + build
./build-all-installers.sh --clean --all
```

Output appears in `target/installer/`.

### Automated Builds (CI/CD)

Push a git tag to trigger GitHub Actions builds for ALL platforms automatically:

```bash
git tag v1.1.0
git push origin v1.1.0
```

This creates a GitHub Release with installers for Windows, macOS, and Linux attached. See `.github/workflows/build-installers.yml`.

---

## Platform-Specific Installation

### Windows

```powershell
# MSI installer (recommended — supports silent install)
msiexec /i "MTA Control Center-1.1.0.msi"

# Silent install (for deployment scripts)
msiexec /i "MTA Control Center-1.1.0.msi" /quiet /norestart

# EXE installer
.\MTA-Control-Center-1.1.0.exe

# Uninstall
# Control Panel → Programs → MTA Control Center → Uninstall
```

Install location: `C:\Program Files\MTA Control Center\`
Data directory: `%APPDATA%\mta-control-center\`

### macOS

```bash
# DMG (recommended)
# 1. Double-click .dmg file
# 2. Drag "MTA Control Center" to Applications
# 3. First launch: right-click → Open (bypasses Gatekeeper for unsigned apps)

# PKG (alternative — installs to /Applications automatically)
sudo installer -pkg "MTA Control Center-1.1.0.pkg" -target /
```

Data directory: `~/Library/Application Support/mta-control-center/`

### Linux

```bash
# Debian / Ubuntu
sudo dpkg -i mta-control-center_1.1.0_amd64.deb

# If dependencies are missing:
sudo apt-get install -f

# Red Hat / Fedora / CentOS
sudo rpm -i mta-control-center-1.1.0-1.x86_64.rpm

# Uninstall
sudo dpkg -r mta-control-center       # Debian
sudo rpm -e mta-control-center         # Red Hat
```

Install location: `/opt/mta-control-center/`
Data directory: `~/.config/mta-control-center/`
Desktop entry: `/usr/share/applications/mta-control-center.desktop`

---

## Code Signing

### Why Sign?

| Without signing                              | With signing                              |
|----------------------------------------------|-------------------------------------------|
| Windows SmartScreen blocks the installer      | Installer runs without warnings           |
| macOS Gatekeeper blocks the app               | App opens normally                        |
| Users must manually bypass security warnings  | Professional, trusted experience          |
| Fine for internal team distribution           | Required for public/commercial distribution|

### Windows Code Signing

#### Option A: Self-Signed Certificate (Free — Internal Use)

```powershell
# 1. Create self-signed code signing certificate
New-SelfSignedCertificate `
  -Type CodeSigningCert `
  -Subject "CN=Agency, O=Agency, C=US" `
  -CertStoreLocation Cert:\CurrentUser\My `
  -NotAfter (Get-Date).AddYears(5)

# 2. Export the certificate
$cert = Get-ChildItem Cert:\CurrentUser\My -CodeSigningCert | Select-Object -First 1
Export-PfxCertificate -Cert $cert -FilePath agency-codesign.pfx -Password (ConvertTo-SecureString -String "YourPassword" -Force -AsPlainText)

# 3. Sign the installer
signtool sign /f agency-codesign.pfx /p "YourPassword" /t http://timestamp.digicert.com /fd sha256 "target\installer\MTA Control Center-1.1.0.msi"

# 4. Distribute the .cer to team (import into Trusted Publishers)
Export-Certificate -Cert $cert -FilePath agency-codesign.cer
```

**On team members' laptops (one-time setup):**
```powershell
# Import your org's certificate as trusted
Import-Certificate -FilePath agency-codesign.cer -CertStoreLocation Cert:\LocalMachine\TrustedPublisher
```

After importing, SmartScreen warnings disappear for your team.

#### Option B: Trusted CA Certificate (~$200-400/year)

For distribution outside your team, purchase from:
- **DigiCert** — https://www.digicert.com/signing/code-signing-certificates
- **Sectigo** — https://sectigo.com/ssl-certificates-tls/code-signing
- **GlobalSign** — https://www.globalsign.com/en/code-signing-certificate

```powershell
# Sign with purchased certificate
signtool sign /f certificate.pfx /p "password" /tr http://timestamp.digicert.com /td sha256 /fd sha256 "MTA Control Center-1.1.0.msi"
```

### macOS Code Signing

#### Option A: Ad-Hoc Signing (Free — Internal Use)

```bash
# Sign the .app bundle (after extracting from DMG or building app-image)
codesign --force --deep -s - "/Applications/MTA Control Center.app"

# Users must right-click → Open on first launch
# macOS will say "unidentified developer" but allow it after confirmation
```

#### Option B: Apple Developer ID ($99/year)

Required for distribution without Gatekeeper warnings.

```bash
# 1. Enroll at https://developer.apple.com/programs/
# 2. Create a "Developer ID Application" certificate in Xcode
# 3. Sign the app
codesign --force --deep --options runtime \
  -s "Developer ID Application: Agency (TEAM_ID)" \
  "/Applications/MTA Control Center.app"

# 4. Notarize (required for macOS 10.15+)
xcrun notarytool submit "MTA Control Center-1.1.0.dmg" \
  --apple-id "your@email.com" \
  --password "app-specific-password" \
  --team-id "TEAM_ID" \
  --wait

# 5. Staple the notarization ticket
xcrun stapler staple "MTA Control Center-1.1.0.dmg"
```

### Linux Package Signing

#### GPG Signing for DEB (Optional for Internal Use)

```bash
# 1. Generate GPG key (if you don't have one)
gpg --gen-key

# 2. Sign the DEB package
dpkg-sig -k YOUR_KEY_ID --sign builder mta-control-center_1.1.0_amd64.deb

# 3. On target machines, import your GPG public key
gpg --export YOUR_KEY_ID | sudo apt-key add -
```

For internal use, Linux packages work fine without signing.

---

## Distribution Methods

### For Internal Teams

| Method                    | Pros                      | Cons                      |
|---------------------------|---------------------------|---------------------------|
| **Network share (SMB/NFS)** | Simple, no setup         | LAN only                  |
| **GitHub Releases**        | Versioned, CI/CD          | Requires GitHub access     |
| **Internal web server**    | HTTP download, trackable  | Needs hosting              |
| **Email / Slack**          | Quick for small team      | No version management      |
| **USB drive**              | Offline, secure           | Manual, no auto-update     |

**Recommended:** Use GitHub Actions CI/CD (already configured). Tag a release → installers auto-build → share the GitHub Release URL with your team.

### Version Update Process

```bash
# 1. Update version in pom.xml (both <version> and <app.version>)
# 2. Update APP_VERSION in build-all-installers.sh
# 3. Update APP_VERSION in .github/workflows/build-installers.yml
# 4. Commit, tag, and push
git add -A
git commit -m "Release v1.2.0"
git tag v1.2.0
git push origin main --tags
# → GitHub Actions auto-builds all installers
```

---

## Troubleshooting

### Windows

| Issue | Solution |
|-------|----------|
| SmartScreen blocks installer | Right-click → Properties → Unblock; or import self-signed cert |
| "Windows protected your PC" | Click "More info" → "Run anyway" |
| MSI fails to build | Install WiX Toolset 3.x: https://wixtoolset.org |
| App won't start after install | Check `%APPDATA%\mta-control-center\logs\` |

### macOS

| Issue | Solution |
|-------|----------|
| "App is damaged" error | `xattr -cr "/Applications/MTA Control Center.app"` |
| Gatekeeper blocks app | Right-click → Open (first time only) |
| ICNS icon missing | Run `./build-all-installers.sh --dmg` (auto-generates) |
| App crashes on M1/M2 | Ensure JDK 21 ARM64 is used for building |

### Linux

| Issue | Solution |
|-------|----------|
| DEB dependency errors | `sudo apt-get install -f` |
| RPM conflicts | `sudo rpm -i --force mta-control-center-*.rpm` |
| No desktop icon | Log out and back in; or run `update-desktop-database` |
| App won't launch | Check `~/.config/mta-control-center/logs/` |
| Display issues (Wayland) | Set `GDK_BACKEND=x11` before launching |

### Build Errors

| Issue | Solution |
|-------|----------|
| jpackage not found | Install full JDK 21+ (not JRE). Check `JAVA_HOME` |
| Shade plugin fails | `mvn clean` then rebuild. Check for dependency conflicts |
| Icon errors | Ensure icons exist in `src/main/resources/icons/` |
| Out of memory | Increase Maven heap: `export MAVEN_OPTS="-Xmx2g"` |

---

## Data & Configuration

### Application Data Locations

| OS      | Path                                              |
|---------|---------------------------------------------------|
| Windows | `%APPDATA%\mta-control-center\`                   |
| macOS   | `~/Library/Application Support/mta-control-center/`|
| Linux   | `~/.config/mta-control-center/`                   |

### What's Stored

| File/Dir          | Purpose                            |
|-------------------|------------------------------------|
| `vault.db`        | Encrypted credentials vault        |
| `config.yaml`     | Application settings               |
| `preferences.json`| User preferences (theme, layout)   |
| `logs/`           | Application logs                   |
| `sessions/`       | Session data                       |

### Migrating to Another Laptop

1. Install the app on the new laptop using the appropriate installer
2. Copy the data directory from the old laptop to the new one
3. Launch the app — it will detect the existing configuration

```bash
# Example: Linux to Linux
scp -r ~/.config/mta-control-center/ user@new-laptop:~/.config/

# Example: Windows (via USB)
# Copy %APPDATA%\mta-control-center\ to the same path on the new machine
```
