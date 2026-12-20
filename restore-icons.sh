#!/usr/bin/env bash
# Restore launcher PNG icons stored as base64 text (uploaded via a text-only path).
set -euo pipefail
cd "$(dirname "$0")"
find app/src/main/res -name '*.png.b64' -print0 | while IFS= read -r -d '' f; do
  base64 -d "$f" > "${f%.b64}"
done
echo "Icons restored."
