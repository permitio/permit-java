#!/usr/bin/env bash
set -euo pipefail

version=8.30.1
digest=551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb
release="https://github.com/gitleaks/gitleaks/releases/download/v$version"
archive="$RUNNER_TEMP/gitleaks.tar.gz"

curl --fail --silent --show-error --location --proto '=https' --retry 3 --max-time 60 \
  --output "$archive" "$release/gitleaks_${version}_linux_x64.tar.gz"
actual=$(sha256sum "$archive" | cut -d ' ' -f 1)
if [[ $actual != "$digest" ]]; then
  echo "::error::Gitleaks checksum mismatch. Verify the release archive." >&2
  exit 2
fi
tar -xzf "$archive" -C "$RUNNER_TEMP" gitleaks
