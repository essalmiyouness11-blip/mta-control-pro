# MTA Control Center - Build & Packaging Guide

This guide explains how to build native installers for MTA Control Center on Linux and Windows.

## Prerequisites

### All Platforms
- **JDK 21 or later** (with jpackage tool)
- **Maven 3.8+**
- **Git** (optional, for version control)

### Linux
- **dpkg** (for DEB packages - Debian/Ubuntu)
- **rpmbuild** (for RPM packages - RHEL/Fedora)
- **ImageMagick** (optional, for icon conversion)

```bash
# Debian/Ubuntu
sudo apt install dpkg-dev rpm imagemagick

# Fedora/RHEL
sudo dnf install rpm-build ImageMagick
```

### Windows
- **WiX Toolset 3.x** (for MSI packages) - Download from https://wixtoolset.org/
- **Inno Setup** (for EXE packages, optional) - Download from https://jrsoftware.org/isinfo.php

## Building

### Linux

```bash
# Navigate to packaging directory
cd packaging

# Run the build script
./build-linux.sh
```

This creates:
- `dist/mta-control-center_1.0.0_amd64.deb` - Debian/Ubuntu package
- `dist/mta-control-center-1.0.0-1.x86_64.rpm` - RHEL/Fedora package
- `dist/MTA-Control-Center-1.0.0-linux.tar.gz` - Portable archive

### Windows

**Using Batch Script:**
```cmd
cd packaging
build-windows.bat
```

**Using PowerShell (recommended):**
```powershell
cd packaging
.\build-windows.ps1

# Options:
.\build-windows.ps1 -SkipMsi        # Skip MSI creation
.\build-windows.ps1 -SkipExe        # Skip EXE creation
.\build-windows.ps1 -PortableOnly   # Only create portable version
```

This creates:
- `dist\MTA Control Center-1.0.0.msi` - MSI installer
- `dist\MTA Control Center-1.0.0.exe` - EXE installer
- `dist\MTA-Control-Center-1.0.0-windows.zip` - Portable archive

## Installation

### Linux (DEB)
```bash
sudo dpkg -i mta-control-center_1.0.0_amd64.deb
# Or with apt
sudo apt install ./mta-control-center_1.0.0_amd64.deb
```

### Linux (RPM)
```bash
sudo rpm -i mta-control-center-1.0.0-1.x86_64.rpm
# Or with dnf
sudo dnf install ./mta-control-center-1.0.0-1.x86_64.rpm
```

### Linux (Portable)
```bash
tar -xzf MTA-Control-Center-1.0.0-linux.tar.gz
./MTA-Control-Center/bin/MTA-Control-Center
```

### Windows (MSI/EXE)
Double-click the installer and follow the wizard.

### Windows (Portable)
Extract the ZIP file and run `MTA-Control-Center\MTA-Control-Center.exe`

## Uninstallation

### Linux (DEB)
```bash
sudo apt remove mta-control-center
```

### Linux (RPM)
```bash
sudo dnf remove mta-control-center
```

### Windows
Use "Add or Remove Programs" in Windows Settings.

## Application Data

User data is stored in:
- **Linux:** `~/.config/mta-control-center/`
- **Windows:** `%APPDATA%\mta-control-center\`

This includes:
- Vault files (encrypted credentials)
- Application settings
- Logs

## Troubleshooting

### Java not found
Make sure JDK 21+ is installed and `JAVA_HOME` is set:

```bash
# Linux
export JAVA_HOME=/path/to/jdk-21
export PATH=$JAVA_HOME/bin:$PATH

# Windows (PowerShell)
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```

### WiX Toolset not found (Windows)
1. Install WiX Toolset 3.x from https://wixtoolset.org/
2. Add WiX to PATH: `C:\Program Files (x86)\WiX Toolset v3.11\bin`

### Missing JavaFX modules
The application bundles JavaFX, but if you see module errors:
```bash
# Add to java options
--module-path /path/to/javafx/lib --add-modules javafx.controls,javafx.fxml,javafx.graphics
```

## Custom Branding

To customize the application:

1. **Icon:** Replace `packaging/icons/mta-control-center.svg` with your icon
2. **App Name:** Edit `pom.xml` properties:
   ```xml
   <app.name>Your App Name</app.name>
   <app.vendor>Your Company</app.vendor>
   ```
3. **About Info:** Edit the constants in `MtaControlApp.java`

## License

Copyright (c) 2024 Agency. All rights reserved.
