#!/usr/bin/env bash
set -euo pipefail

# GitHub creates a missing environment without protection when a job names it. Check through
# the API first, so a deleted or weakened environment stops the release.
for name in "$@"; do
  if ! environment=$(gh api "repos/$GITHUB_REPOSITORY/environments/$name"); then
    echo "::error::Cannot read the $name environment. An admin must create it first."
    exit 1
  fi
  if ! jq -e --arg name "$name" '.name == $name and .can_admins_bypass == false
    and .deployment_branch_policy != null
    and any(.protection_rules[]?; .type == "required_reviewers"
      and .prevent_self_review and (.reviewers | length > 0))' \
    <<<"$environment" >/dev/null; then
    echo "::error::The $name environment needs required reviewers, no self-review, no admin" \
      "bypass and a list of allowed branches and tags."
    exit 1
  fi
  echo "The $name environment requires a review."
done
