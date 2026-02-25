#
# MTA Control Center - Windows Build Script (PowerShell)
# Creates MSI and EXE installers
#

param(
    [switch]$SkipMsi,
    [switch]$SkipExe,
    [switch]$PortableOnly
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectDir = Split-Path -Parent $ScriptDir
$BuildDir = Join-Path $ProjectDir "target"
$DistDir = Join-Path $ProjectDir "dist"
$AppName = "MTA Control Center"
$AppVersion = "1.1.0"
$MainJar = "mta-control-center-$AppVersion-shaded.jar"
$IconPath = Join-Path $ScriptDir "icons\mta-control-center.ico"

function Write-Header {
    param([string]$Text)
    Write-Host ""
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host "  $Text" -ForegroundColor Cyan
    Write-Host "========================================" -ForegroundColor Cyan
}

function Write-Success {
    param([string]$Text)
    Write-Host "[OK] $Text" -ForegroundColor Green
}

function Write-Warning {
    param([string]$Text)
    Write-Host "[WARN] $Text" -ForegroundColor Yellow
}

function Write-Error {
    param([string]$Text)
    Write-Host "[ERROR] $Text" -ForegroundColor Red
}

# Banner
Write-Host ""
Write-Host "╔══════════════════════════════════════════════════╗" -ForegroundColor Blue
Write-Host "║     MTA Control Center - Windows Build Script    ║" -ForegroundColor Blue
Write-Host "╚══════════════════════════════════════════════════╝" -ForegroundColor Blue
Write-Host ""

# Check Java
Write-Header "Checking Java Installation"

try {
    $javaVersion = java -version 2>&1 | Select-String "version" | ForEach-Object { $_.ToString() }
    if ($javaVersion -match '"(\d+)') {
        $majorVersion = [int]$Matches[1]
        if ($majorVersion -lt 21) {
            Write-Error "Java 21 or later is required. Found version: $majorVersion"
            exit 1
        }
        Write-Success "Java $majorVersion found"
    }
} catch {
    Write-Error "Java is not installed or not in PATH"
    exit 1
}

# Check jpackage
try {
    $null = jpackage --version 2>&1
    Write-Success "jpackage found"
} catch {
    Write-Error "jpackage not found. Make sure JDK 21+ is properly installed."
    exit 1
}

# Build application
Write-Header "Building Application"

Push-Location $ProjectDir
try {
    Write-Host "Running Maven build..."
    & mvn clean package -DskipTests -q
    if ($LASTEXITCODE -ne 0) {
        throw "Maven build failed"
    }

    $jarPath = Join-Path $BuildDir $MainJar
    if (-not (Test-Path $jarPath)) {
        throw "Build artifact not found: $MainJar"
    }
    Write-Success "Application built successfully"
} catch {
    Write-Error $_.Exception.Message
    exit 1
} finally {
    Pop-Location
}

# Prepare dist directory
Write-Header "Preparing Distribution Directory"

if (Test-Path $DistDir) {
    Remove-Item -Recurse -Force $DistDir
}
New-Item -ItemType Directory -Path $DistDir | Out-Null
Write-Success "Distribution directory ready: $DistDir"

# Common jpackage arguments
$CommonArgs = @(
    "--input", $BuildDir,
    "--dest", $DistDir,
    "--name", $AppName,
    "--app-version", $AppVersion,
    "--vendor", "Agency",
    "--description", "Enterprise Control Panel for Email Infrastructure Management",
    "--copyright", "Copyright 2024 Agency",
    "--main-jar", $MainJar,
    "--main-class", "com.agency.mtacontrol.Launcher",
    "--java-options", "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED",
    "--java-options", "-Xms64m",
    "--java-options", "-Xmx512m",
    "--java-options", "-XX:+UseG1GC",
    "--java-options", "-XX:MaxGCPauseMillis=100",
    "--java-options", "-XX:+UseStringDeduplication",
    "--java-options", "-XX:MaxMetaspaceSize=128m"
)

if (Test-Path $IconPath) {
    $CommonArgs += "--icon", $IconPath
}

# Build portable app
Write-Header "Building Portable App"

$AppImageArgs = $CommonArgs + @(
    "--type", "app-image"
)
# Change name for app-image to avoid spaces
$AppImageArgs = $AppImageArgs -replace "MTA Control Center", "MTA-Control-Center"

try {
    & jpackage @AppImageArgs
    Write-Success "Portable app created"

    # Create ZIP archive
    $zipPath = Join-Path $DistDir "MTA-Control-Center-$AppVersion-windows.zip"
    $appImagePath = Join-Path $DistDir "MTA-Control-Center"
    if (Test-Path $appImagePath) {
        Compress-Archive -Path $appImagePath -DestinationPath $zipPath -Force
        Write-Success "ZIP archive created: $zipPath"
    }
} catch {
    Write-Warning "Portable app build failed: $($_.Exception.Message)"
}

if (-not $PortableOnly) {
    # Build MSI installer
    if (-not $SkipMsi) {
        Write-Header "Building MSI Installer"

        $MsiArgs = $CommonArgs + @(
            "--type", "msi",
            "--win-dir-chooser",
            "--win-menu",
            "--win-menu-group", "MTA Control Center",
            "--win-shortcut",
            "--win-shortcut-prompt"
        )

        try {
            & jpackage @MsiArgs
            Write-Success "MSI installer created"
        } catch {
            Write-Warning "MSI build failed: $($_.Exception.Message)"
        }
    }

    # Build EXE installer
    if (-not $SkipExe) {
        Write-Header "Building EXE Installer"

        $ExeArgs = $CommonArgs + @(
            "--type", "exe",
            "--win-dir-chooser",
            "--win-menu",
            "--win-menu-group", "MTA Control Center",
            "--win-shortcut",
            "--win-shortcut-prompt"
        )

        try {
            & jpackage @ExeArgs
            Write-Success "EXE installer created"
        } catch {
            Write-Warning "EXE build failed: $($_.Exception.Message)"
        }
    }
}

# Summary
Write-Header "Build Complete!"
Write-Host ""
Write-Host "Packages created in: $DistDir" -ForegroundColor Green
Write-Host ""
Get-ChildItem $DistDir | Format-Table Name, Length, LastWriteTime -AutoSize
