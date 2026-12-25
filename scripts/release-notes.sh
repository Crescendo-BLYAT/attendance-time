#!/bin/sh
# Prints the CHANGELOG.md section for one version, and fails if it is missing or empty.
# Usage: scripts/release-notes.sh 1.0.1
set -eu
cd "$(dirname "$0")/.."

notes=$(awk -v version="$1" '
  /^## / { found = ($2 == version); next }
  found
' CHANGELOG.md)

if [ -z "$(printf '%s' "$notes" | tr -d '[:space:]')" ]; then
  echo "CHANGELOG.md has no notes for version $1. Add a \"## $1 - YYYY-MM-DD\" section." >&2
  exit 1
fi
printf '%s\n' "$notes" | sed '/./,$!d'
