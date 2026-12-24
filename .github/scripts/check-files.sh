#!/usr/bin/env bash
set -euo pipefail

# The digest comes from a job output, so a replaced artifact cannot vouch for itself.
directory=${1:?Usage: check-files.sh DIRECTORY SHA256SUMS_DIGEST}
digest=${2:?Usage: check-files.sh DIRECTORY SHA256SUMS_DIGEST}
cd "$directory"
printf '%s  SHA256SUMS\n' "$digest" | sha256sum --check -
sha256sum --check SHA256SUMS
# sha256sum ignores other files, but the publish job attests every JAR that it finds here.
listed=$(cut -c 67- SHA256SUMS | LC_ALL=C sort)
found=$(find . ! -type d ! -path ./SHA256SUMS | cut -c 3- | LC_ALL=C sort)
if [[ $found != "$listed" ]]; then
  echo "::error::$directory has files that its manifest does not list."
  exit 1
fi
