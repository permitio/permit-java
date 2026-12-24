#!/usr/bin/env bash
set -euo pipefail

# The weekly report distinguishes findings (1) from an incomplete scan (2).
report=${1:?Usage: audit.sh OUTPUT.json}
status=0
"$RUNNER_TEMP/osv-scanner" scan source --lockfile gradle.lockfile \
  --lockfile api-specs/gradle.lockfile --lockfile strict-nullness/gradle.lockfile \
  --all-packages --format json >"$report" || status=$?
node .github/scripts/osv-audit.ts "$report" "$status"
