#!/usr/bin/env bash
# Restore launcher PNG icons stored as base64 text (uploaded via a text-only path).
# The .b64 files must leave res/ afterwards, otherwise the Android resource
# merger rejects them as duplicate/invalid resources next to the restored PNGs.
set -euo pipefail
cd "$(dirname "$0")"
find app/src/main/res -name '*.png.b64' -print0 | while IFS= read -r -d '' f; do
  base64 -d "$f" > "${f%.b64}"
  backup=".restored-icons-backup/$(dirname "${f#app/src/main/res/}")"
  mkdir -p "$backup"
  mv "$f" "$backup/"
done
echo "Icons restored."
