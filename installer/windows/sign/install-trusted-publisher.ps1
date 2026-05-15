# ============================================================================
# MTA Control Center - Import the team code-signing cert as a trusted publisher
# ============================================================================
# RUN ME ONCE per Windows machine, BEFORE installing the MTA Control Center.
# After this runs successfully, Windows will trust installers signed by the
# team key — no more SmartScreen "Unknown publisher" warning, and Defender
# stops flagging the signed installer for verification.
#
# Requires: Administrator PowerShell (the cert stores are machine-level).
#
# Usage:
#   .\install-trusted-publisher.ps1
#       (looks for mta-codesign.cer in the same folder as this script)
#
#   .\install-trusted-publisher.ps1 -CerPath C:\path\to\mta-codesign.cer
# ============================================================================

param(
    [string]$CerPath = (Join-Path $PSScriptRoot "mta-codesign.cer")
)

# Self-elevate if not running as admin.
$isAdmin = ([Security.Principal.WindowsPrincipal] [Security.Principal.WindowsIdentity]::GetCurrent())`
           .IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "Re-launching as Administrator..." -ForegroundColor Yellow
    Start-Process powershell -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -CerPath `"$CerPath`"" -Verb RunAs
    exit
}

if (-not (Test-Path $CerPath)) {
    Write-Host "Certificate file not found: $CerPath" -ForegroundColor Red
    Write-Host "Place mta-codesign.cer next to this script, or pass -CerPath." -ForegroundColor Yellow
    Read-Host "Press Enter to exit"
    exit 1
}

Write-Host "Importing $CerPath into:" -ForegroundColor Cyan
Write-Host "  * LocalMachine\Root              (Trusted Root Certification Authorities)"
Write-Host "  * LocalMachine\TrustedPublisher  (Trusted Publishers)"
Write-Host ""

try {
    Import-Certificate -FilePath $CerPath -CertStoreLocation "Cert:\LocalMachine\Root" | Out-Null
    Import-Certificate -FilePath $CerPath -CertStoreLocation "Cert:\LocalMachine\TrustedPublisher" | Out-Null
} catch {
    Write-Host "Import failed: $_" -ForegroundColor Red
    Read-Host "Press Enter to exit"
    exit 1
}

Write-Host "Done. This machine now trusts installers signed by the team key." -ForegroundColor Green
Write-Host ""
Write-Host "You can now run the signed MTA Control Center installer normally," -ForegroundColor Green
Write-Host "without SmartScreen warnings or AV verification prompts." -ForegroundColor Green
Write-Host ""
Read-Host "Press Enter to close"
