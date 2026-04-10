#!/usr/bin/env bash
# Downloads the bundled TTF fonts (Inter + JetBrains Mono) that FontLoader
# looks for at startup. Re-runnable — existing files are overwritten with the
# latest upstream versions.
#
# Requires: curl, unzip

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FONT_DIR="$SCRIPT_DIR/../src/main/resources/fonts"

INTER_VERSION="4.0"
INTER_URL="https://github.com/rsms/inter/releases/download/v${INTER_VERSION}/Inter-${INTER_VERSION}.zip"

JBMONO_VERSION="2.304"
JBMONO_URL="https://github.com/JetBrains/JetBrainsMono/releases/download/v${JBMONO_VERSION}/JetBrainsMono-${JBMONO_VERSION}.zip"

TMPDIR=$(mktemp -d)
trap 'rm -rf "$TMPDIR"' EXIT

mkdir -p "$FONT_DIR"

echo "== Downloading Inter v${INTER_VERSION}..."
curl -sSL "$INTER_URL" -o "$TMPDIR/inter.zip"
unzip -qo "$TMPDIR/inter.zip" -d "$TMPDIR/inter"
for weight in Regular Medium SemiBold Bold; do
    src=$(find "$TMPDIR/inter" -type f -name "Inter-${weight}.ttf" | head -n1)
    if [[ -n "$src" ]]; then
        cp "$src" "$FONT_DIR/Inter-${weight}.ttf"
        echo "  installed Inter-${weight}.ttf"
    else
        echo "  WARN: Inter-${weight}.ttf not found in archive"
    fi
done

echo "== Downloading JetBrains Mono v${JBMONO_VERSION}..."
curl -sSL "$JBMONO_URL" -o "$TMPDIR/jbmono.zip"
unzip -qo "$TMPDIR/jbmono.zip" -d "$TMPDIR/jbmono"
for weight in Regular Bold; do
    src=$(find "$TMPDIR/jbmono" -type f -name "JetBrainsMono-${weight}.ttf" | head -n1)
    if [[ -n "$src" ]]; then
        cp "$src" "$FONT_DIR/JetBrainsMono-${weight}.ttf"
        echo "  installed JetBrainsMono-${weight}.ttf"
    else
        echo "  WARN: JetBrainsMono-${weight}.ttf not found in archive"
    fi
done

echo
echo "Done. Installed fonts in: $FONT_DIR"
ls -1 "$FONT_DIR" | grep -E '\.ttf$' || true
