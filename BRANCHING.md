# Branching & Release Model

This repo runs two parallel tracks. Know which one you're on before you commit.

## `main` — stable (v1.x)

The code the team is currently running in production. Only hotfixes land here.

- **Tag format**: `v1.x.y`
- **Installer workflow**: `.github/workflows/build-installers.yml`
- **Tag trigger**: `v1.*`
- **App identity**: *MTA Control Center* (the name users have in their Start Menu / Applications)
- **Data location**: `~/.config/mta-control-center/` (Linux/macOS), `%APPDATA%\mta-control-center\` (Windows)
- **S3 bucket**: production team bucket

Rules for `main`:
- No new features. Bugs and security fixes only.
- Every fix here is cherry-picked or merged into `v2-multiuser` so v2 doesn't drift.
- No schema changes to vault, workspace, audit log — v2 users reading v1 data must still work.

## `v2-multiuser` — preview (v2.x)

Where the multi-user architecture rewrite happens (per-user vaults, team vault with revisions, resource leasing, etc.). Builds distinct installers so testers can run v1 stable and v2 preview side-by-side on the same machine.

- **Tag format**: `v2.0.0-dev.N`, `v2.0.0-rc.N`, eventually `v2.0.0`
- **Installer workflow**: `.github/workflows/build-preview-installers.yml`
- **Tag trigger**: `v2.*`
- **App identity**: *MTA Control Center (Preview)* — separate Start Menu entry
- **Linux package name**: `mta-control-center-preview` (coexists with `mta-control-center`)
- **Data location**: separate dir (e.g. `~/.config/mta-control-center-preview/`) — set by the `channel=preview` bootstrap flag
- **S3 bucket**: dev/staging bucket, never the production one
- **Release marking**: `prerelease: true`

Rules for `v2-multiuser`:
- New architecture work lands here, not on `main`.
- Frequent dev-tag releases are fine (`v2.0.0-dev.1`, `v2.0.0-dev.2`, …) — internal testers pull them.
- Breaking data-format changes are fine *as long as* v2 refuses to open v1 data with a clear error, and vice versa.
- Merge `main` → `v2-multiuser` whenever a hotfix lands, so v2 inherits the fix.

## When to cut a release

### v1 hotfix (`main`)
```
git checkout main
# fix the bug
git commit ...
git tag v1.6.10
git push origin main v1.6.10
```
→ GH Actions builds standard installers, uploads as a non-prerelease GitHub release.

### v2 preview (`v2-multiuser`)
```
git checkout v2-multiuser
# feature work
git commit ...
git tag v2.0.0-dev.5
git push origin v2-multiuser v2.0.0-dev.5
```
→ GH Actions builds *Preview* installers, uploads as a **prerelease** GitHub release tagged as v2.

## Keeping v2 in sync with main

After every merge to `main`:
```
git checkout v2-multiuser
git merge main
# resolve any conflicts
git push
```

## Graduation — when v2 becomes the new main

1. `v2.0.0-rc.N` period — cut release candidates, broader team tests alongside v1 stable.
2. Ship `v2.0.0` from `v2-multiuser`.
3. Freeze `main`.
4. Fast-forward `main` to `v2-multiuser`.
5. Delete `v2-multiuser` (or keep as archive).
6. Rename workflows: `build-preview-installers.yml` → deleted; `build-installers.yml` becomes the v2 one.
7. Document the migration path for v1 → v2 data.

## Data boundary guarantees

The single most important rule: **the two tracks MUST NOT share a data bucket or vault file.** They can read each other's git history and borrow code patterns, but they never write to the same place.

- v1 preview: **never** writes to the v2 dev S3 bucket
- v2 preview: **never** writes to the v1 production S3 bucket
- A user with both installers has two independent data dirs

This is enforced via the `channel` bootstrap config, which picks the S3 bucket name and data dir.
