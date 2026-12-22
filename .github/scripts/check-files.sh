#!/usr/bin/env bash
set -euo pipefail

# The digest comes from a job output, so a replaced artifact cannot vouch for itself.
directory=${1:?Usage: check-files.sh DIRECTORY SHA256SUMS_DIGEST}
digest=${2:?Usage: check-files.sh DIRECTORY SHA256SUMS_DIGEST}
cd "$directory"
printf '%s  SHA256SUMS\n' "$digest" | sha256sum --check -
sha256sum --check SHA256SUMS
