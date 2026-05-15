# ============================================================================
# MTA Control Center - Sign an installer (or any .exe/.msi/.dll)
# ============================================================================
# Run AFTER build-installer.bat produces an MSI/EXE.
# Reads the cert from .\mta-codesign.pfx (created by 1-create-cert.ps1).
#
# Usage:
#   .\2-sign-installer.ps1 -InstallerPath ..\..\target\installer\MTA-Control-Center-2.1.0.msi
#   .\2-sign-installer.ps1 -InstallerPath ..\..\target\installer\<file> -PfxPath C:\path\mta-codesign.pfx
#
# Notes:
#   * signtool.exe ships with the Windows 10/11 SDK. If missing, install
#     the "Windows SDK Signing Tools" feature from Visual Studio Installer.
#   * Uses RFC-3161 timestamping (DigiCert) so the signature stays valid
#     past cert expiry. Skip with -SkipTimestamp if offline.
# ============================================================================

param(
    [Parameter(Mandatory = $true)]
    [string]$InstallerPath,

    [string]$PfxPath = (Join-Path $PSScriptRoot "mta-codesign.pfx"),

    [SecureString]$PfxPassword,

    [string]$TimestampUrl = "http://timestamp.digicert.com",

    [switch]$SkipTimestamp
)

# Locate signtool.exe — search the standard Windows SDK locations.
$candidates = @(
    "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe",
    "${env:ProgramFiles(x86)}\Windows Kits\10\bin\x64\signtool.exe",
    "${env:ProgramFiles}\Windows Kits\10\bin\*\x64\signtool.exe"
)
$signtool = $null
foreach ($c in $candidates) {
    $found = Get-ChildItem $c -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1
    if ($found) { $signtool = $found.FullName; break }
}
if (-not $signtool) {
    Write-Host "signtool.exe not found. Install the Windows 10/11 SDK Signing Tools." -ForegroundColor Red
    Write-Host "Quick install: winget install Microsoft.WindowsSDK" -ForegroundColor Yellow
    exit 1
}
Write-Host "signtool: $signtool" -ForegroundColor DarkGray

if (-not (Test-Path $InstallerPath)) {
    Write-Host "Installer not found: $InstallerPath" -ForegroundColor Red
    exit 1
}
if (-not (Test-Path $PfxPath)) {
    Write-Host "PFX not found: $PfxPath  (run 1-create-cert.ps1 first)" -ForegroundColor Red
    exit 1
}

if (-not $PfxPassword) {
    $PfxPassword = Read-Host -AsSecureString "PFX passphrase"
}
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($PfxPassword)
$plainPwd = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
[System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)

$args = @(
    "sign",
    "/fd", "SHA256",
    "/f", "`"$PfxPath`"",
    "/p", "`"$plainPwd`""
)
if (-not $SkipTimestamp) {
    $args += @("/tr", $TimestampUrl, "/td", "SHA256")
}
$args += "`"$InstallerPath`""

Write-Host "Signing: $InstallerPath" -ForegroundColor Cyan
$cmd = "& `"$signtool`" " + ($args -join " ")
Invoke-Expression $cmd
$rc = $LASTEXITCODE
$plainPwd = $null

if ($rc -ne 0) {
    Write-Host "Signing failed (exit $rc)." -ForegroundColor Red
    exit $rc
}

Write-Host ""
Write-Host "Verifying signature..." -ForegroundColor Cyan
& $signtool verify /pa /v $InstallerPath
if ($LASTEXITCODE -ne 0) {
    Write-Host "Verification reported issues — file is signed but the chain may not be trusted on this machine yet." -ForegroundColor Yellow
    Write-Host "That's expected before the cert is imported into Trusted Publishers." -ForegroundColor Yellow
}

Write-Host ""
Write-Host "Done. Signed file: $InstallerPath" -ForegroundColor Green
