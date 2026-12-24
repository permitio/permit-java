#!/usr/bin/env bash
# Counts the open Dependabot pull requests and how many days the oldest has been
# open, for the weekly Slack notice (the notify job of security.yml): step outputs
# `open` and `oldest_days` (empty when none is open). Needs GH_TOKEN with
# pull-requests: read, and GITHUB_REPOSITORY.
#
# Exit codes: 0 counted; 1 the GitHub API call failed.
set -euo pipefail

if ! prs=$(gh pr list --repo "${GITHUB_REPOSITORY:?}" --app dependabot --state open \
  --limit 200 --json createdAt); then
  echo "::warning title=Dependabot queue not counted::gh pr list failed."
  exit 1
fi
now=$(date -u +%s)
open=$(jq -e 'select(type == "array") | length' <<<"${prs}")
oldest_days=$(jq -r --argjson now "${now}" \
  'map(.createdAt | fromdateiso8601) | min
  | if . == null then "" else (($now - .) / 86400 | floor) end' \
  <<<"${prs}")
echo "${open} open Dependabot pull request(s); the oldest is ${oldest_days:-no} day(s) old."
printf '%s\n' "open=${open}" "oldest_days=${oldest_days}" >>"${GITHUB_OUTPUT:-/dev/null}"
