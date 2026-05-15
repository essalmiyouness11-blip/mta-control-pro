# Windows Code Signing (Self-Signed, Team-Trusted)

Free signing setup for team-internal Windows distribution. Eliminates SmartScreen
"Unknown publisher" blocks and the Defender "verify this file" prompt on
machines that have imported the team certificate.

## What's in here

| File | Purpose | Who runs it | When |
|------|---------|-------------|------|
| `1-create-cert.ps1` | Generates a self-signed code-signing cert | Release builder | **Once**, on the build machine |
| `2-sign-installer.ps1` | Signs an MSI/EXE with the team cert | Release builder | After every `build-installer.bat` |
| `install-trusted-publisher.ps1` | Imports the public cert as trusted | Each end user | **Once** per Windows machine |
| `mta-codesign.pfx` | Private key + cert (created by step 1) | — | **DO NOT COMMIT** (`.gitignore`'d) |
| `mta-codesign.cer` | Public cert — distribute with installer | — | Shipped to users |

## One-time setup (release builder)

```powershell
cd installer\windows\sign
.\1-create-cert.ps1
# enter a passphrase when prompted — you'll need it every time you sign
```

This creates `mta-codesign.pfx` (private, keep secret) and
`mta-codesign.cer` (public, hand out to users).

## Build & sign a release

```powershell
# From repo root:
build-installer.bat --msi

# Sign the produced installer:
cd installer\windows\sign
.\2-sign-installer.ps1 -InstallerPath ..\..\..\target\installer\MTA-Control-Center-2.1.0.msi
```

The `2-sign-installer.ps1` script uses RFC-3161 timestamping so signatures
remain valid past the cert's 5-year expiry.

If `signtool.exe` is missing, install it via:

```powershell
winget install Microsoft.WindowsSDK
```

## One-time setup (each end user)

Ship the user **two files**:

1. The signed installer (`MTA-Control-Center-X.Y.Z.msi`)
2. `mta-codesign.cer` (the public cert)
3. `install-trusted-publisher.ps1` (this folder's import script)

Then have them run, as Administrator:

```powershell
.\install-trusted-publisher.ps1
```

It auto-elevates if not already admin. After it finishes, the user can run
the signed MSI/EXE installer with no SmartScreen warning and no AV
verification prompt.

## Threat model — what this does and doesn't do

| | Self-signed (this setup) | Commercial EV cert |
|--|---|---|
| Cost | **Free** | ~$400/yr |
| Works on team machines (cert imported) | Yes | Yes |
| Works on random machines (no cert imported) | **No** — SmartScreen still blocks | Yes — instant trust |
| Stops Defender heuristic scans | Yes (on trusted machines) | Yes (everywhere) |
| Survives losing the `.pfx` | No — regenerate + redistribute | No — but renewable via CA |

Self-signed = **good enough for an internal team app**, not for public distribution.

## Rolling the key

The cert is valid for 5 years. To rotate before expiry:

1. Re-run `1-create-cert.ps1` (this overwrites the old PFX/CER)
2. Re-sign the next release
3. Re-distribute the new `mta-codesign.cer` + import script to all users

Existing signed installers remain trusted as long as users haven't removed
the old cert from their stores.

## What happens if a user skips the import?

The signed installer still runs, but:

- SmartScreen shows "Windows protected your PC" → user clicks "More info → Run anyway"
- Defender may queue the file for cloud verification (a few seconds)
- The installer otherwise works fine

So this is **opt-in trust** — users without the cert import experience the
same warnings as before, just on a signed file instead of an unsigned one.
