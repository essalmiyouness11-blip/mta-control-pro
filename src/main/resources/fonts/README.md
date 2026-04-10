# Bundled Fonts

This directory is where the application looks for bundled TTF fonts at startup.
[FontLoader](../../java/com/agency/mtacontrol/ui/FontLoader.java) auto-loads any
of the following files if present and registers them with JavaFX, so the CSS
`font-family` stacks that reference **Inter** and **JetBrains Mono** pick them
up automatically.

## Expected filenames

```
Inter-Regular.ttf
Inter-Medium.ttf
Inter-SemiBold.ttf
Inter-Bold.ttf
JetBrainsMono-Regular.ttf
JetBrainsMono-Bold.ttf
```

## Why the fonts aren't checked in

These are third-party fonts shipped under the SIL Open Font License. We don't
commit the TTFs directly to keep the repository lean and to avoid redistributing
binary assets. The app falls back gracefully to system fonts if the files are
missing — you'll only see a subtle typography difference.

## How to install them

### Option 1 — download script

Run from the repo root:

```bash
./scripts/download-fonts.sh
```

This pulls the latest SIL OFL-licensed releases of Inter and JetBrains Mono
from their official GitHub release pages and drops the required TTFs into this
directory.

### Option 2 — manual

1. **Inter** — download from [rsms/inter releases](https://github.com/rsms/inter/releases)
   and copy `Inter-Regular.ttf`, `Inter-Medium.ttf`, `Inter-SemiBold.ttf`, and
   `Inter-Bold.ttf` here.
2. **JetBrains Mono** — download from
   [JetBrains/JetBrainsMono releases](https://github.com/JetBrains/JetBrainsMono/releases)
   and copy `JetBrainsMono-Regular.ttf` and `JetBrainsMono-Bold.ttf` here.

After copying, rebuild the project:

```bash
mvn clean package
```

## Licensing

Both fonts are distributed under the SIL Open Font License 1.1, which allows
embedding and redistribution. See each upstream repository for the full license
text.
