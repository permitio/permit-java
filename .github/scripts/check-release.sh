#!/usr/bin/env bash
set -euo pipefail

fail() {
  echo "::error::$1"
  exit 1
}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
artifact=$(bash "$scripts/release-line.sh" artifact)
declared=$(bash "$scripts/release-line.sh" version)
java=$(bash "$scripts/release-line.sh" java)

case $GITHUB_EVENT_NAME in
release)
  version=$RELEASE_TAG
  number='(0|[1-9][0-9]*)'
  tag_pattern="^$number\\.$number\\.$number(-rc\\.[1-9][0-9]*)?$"
  if [[ ! $version =~ $tag_pattern || $GITHUB_REF != "refs/tags/$version" ]]; then
    fail "Release tags must match the published version, such as 1.2.3 or 1.2.3-rc.1."
  fi
  prerelease=false
  if [[ $version == *-* ]]; then prerelease=true; fi
  if [[ $RELEASE_PRERELEASE != "$prerelease" ]]; then
    fail "The release prerelease flag must agree with the version suffix."
  fi
  if [[ ${version%%-*} != "$declared" ]]; then
    fail "The tag says $version but build.gradle declares $declared."
  fi
  ;;
workflow_dispatch)
  # A version of its own keeps rehearsal files away from the staged copy of a real release.
  version=$declared-rehearsal.$GITHUB_RUN_ID
  ;;
*) fail "Releases cannot start from a $GITHUB_EVENT_NAME event." ;;
esac

if [[ $(git rev-parse HEAD) != "$GITHUB_SHA" ]]; then
  fail "The checkout does not match the release commit."
fi
branches=$(git for-each-ref --contains "$GITHUB_SHA" --format='%(refname)' \
  refs/remotes/origin/master refs/remotes/origin/release/)
if [[ -z $branches ]]; then
  fail "The release commit must already be on master or a release/* branch."
fi

if ! awk -v heading="## $declared" '
  /^## / {inside = ($0 == heading); next}
  inside && NF {found = 1}
  END {exit !found}' CHANGELOG.md; then
  fail "CHANGELOG.md needs notes under a '## $declared' heading."
fi

checks=$(gh api \
  "repos/$GITHUB_REPOSITORY/commits/$GITHUB_SHA/check-runs?check_name=CI&filter=latest")
if ! jq -e '[.check_runs[] | select(.app.slug == "github-actions")]
  | length > 0 and all(.[]; .conclusion == "success")' <<<"$checks" >/dev/null; then
  fail "The CI check has not passed on $GITHUB_SHA. Wait for it or fix it, then rerun."
fi

printf '%s\n' "version=$version" "artifact=$artifact" "java=$java" >>"$GITHUB_OUTPUT"
echo "Checked io.permit:$artifact:$version"
