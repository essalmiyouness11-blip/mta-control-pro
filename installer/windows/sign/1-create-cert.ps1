# ============================================================================
# MTA Control Center - Self-Signed Code-Signing Certificate (one-time setup)
# ============================================================================
# Run this ONCE on the machine that will build/sign release installers.
# Produces three files in the current directory:
#   * mta-codesign.pfx   <- private key + cert. KEEP SECRET. Used to sign.
#   * mta-codesign.cer   <- public cert. Distribute to your team.
#   * mta-codesign.thumbprint.txt <- fingerprint string for the sign script.
#
# Cert validity: 5 years. Re-run before expiry to roll the key.
# Trust scope: only machines that import mta-codesign.cer into the
# "Trusted Root Certification Authorities" + "Trusted Publishers" stores
# will treat your signed installer as trusted.
#
# Usage:
#   PowerShell (Admin): .\1-create-cert.ps1
#   Or with a passphrase: .\1-create-cert.ps1 -PfxPassword (Read-Host -AsSecureString)
# ============================================================================

param(
    [SecureString]$PfxPassword,
    [string]$Subject = "CN=Agency MTA Control Center, O=Agency, C=US"
)

if (-not $PfxPassword) {
    $PfxPassword = Read-Host -AsSecureString "Enter a passphrase to protect the .pfx (you'll need this when signing)"
}

Write-Host "Generating self-signed code-signing cert..." -ForegroundColor Cyan

$cert = New-SelfSignedCertificate `
    -Type CodeSigningCert `
    -Subject $Subject `
    -KeyAlgorithm RSA `
    -KeyLength 4096 `
    -HashAlgorithm SHA256 `
    -CertStoreLocation "Cert:\CurrentUser\My" `
    -NotAfter (Get-Date).AddYears(5) `
    -KeyExportPolicy Exportable `
    -KeyUsage DigitalSignature

if (-not $cert) {
    Write-Host "Cert generation failed." -ForegroundColor Red
    exit 1
}

$thumbprint = $cert.Thumbprint
$pfxPath = Join-Path (Get-Location) "mta-codesign.pfx"
$cerPath = Join-Path (Get-Location) "mta-codesign.cer"
$tpPath  = Join-Path (Get-Location) "mta-codesign.thumbprint.txt"

Export-PfxCertificate -Cert "Cert:\CurrentUser\My\$thumbprint" -FilePath $pfxPath -Password $PfxPassword | Out-Null
Export-Certificate    -Cert "Cert:\CurrentUser\My\$thumbprint" -FilePath $cerPath | Out-Null
$thumbprint | Out-File -FilePath $tpPath -Encoding ASCII

Write-Host ""
Write-Host "Generated:" -ForegroundColor Green
Write-Host "  $pfxPath   (PRIVATE - keep off git, use to sign)"
Write-Host "  $cerPath   (PUBLIC  - distribute to users to import)"
Write-Host "  $tpPath    (thumbprint reference)"
Write-Host ""
Write-Host "Thumbprint: $thumbprint" -ForegroundColor Yellow
Write-Host ""
Write-Host "Next steps:" -ForegroundColor Cyan
Write-Host "  1. Build the installer with: build-installer.bat --msi"
Write-Host "  2. Sign it with:             .\2-sign-installer.ps1 -InstallerPath ..\..\target\installer\<file>.msi"
Write-Host "  3. Ship the signed installer + mta-codesign.cer to your team"
Write-Host "  4. Each user runs:           .\install-trusted-publisher.ps1 -CerPath mta-codesign.cer"
