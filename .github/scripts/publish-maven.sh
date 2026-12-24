#!/usr/bin/env bash
set -euo pipefail

# Merge the files that maven-repository.ts added to the checkout into permitio/maven. Its check
# proves that this workflow built them, and its merge deploys them to maven.permit.io.
: "${GH_TOKEN:?Get a token of the app that may write to permitio/maven}"
repository=permitio/maven
title="Add io.permit:$ARTIFACT_ID:$RELEASE_VERSION"
branch=release/$ARTIFACT_ID-$RELEASE_VERSION
cd "$RUNNER_TEMP/maven"
git add public/io
if git diff --cached --quiet; then
  echo "$repository already has io.permit:$ARTIFACT_ID:$RELEASE_VERSION"
  exit 0
fi
bot="${APP_SLUG}[bot]"
git -c user.name="$bot" -c user.email="$bot@users.noreply.github.com" \
  commit --quiet --message "$title"
commit=$(git rev-parse HEAD)
# An earlier attempt may have left its branch. gh reads the token from the environment.
git -c credential.helper= -c credential.helper='!gh auth git-credential' \
  push --quiet --force origin "HEAD:refs/heads/$branch"

# Anyone can open a pull request from a fork whose branch has the same name.
number=$(gh pr list --repo "$repository" --base main --head "$branch" \
  --json number,isCrossRepository --jq 'map(select(.isCrossRepository | not))[0].number // ""')
if [[ -z $number ]]; then
  run=$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID
  url=$(gh pr create --repo "$repository" --base main --head "$branch" --title "$title" \
    --body "Published by $run")
  number=${url##*/}
fi
echo "Waiting for the check of https://github.com/$repository/pull/$number"

for ((attempt = 1; attempt <= ${ATTEMPTS:-90}; attempt++)); do
  state=$(gh pr view "$number" --repo "$repository" \
    --json headRefOid,mergeStateStatus,statusCheckRollup | jq -r --arg commit "$commit" '
      # A cancelled run leaves its results behind, so only the newest of each check counts.
      (.statusCheckRollup // []) as $checks
      | if .headRefOid != $commit then "OUTDATED"
        elif any($checks[]; (.status // "COMPLETED") != "COMPLETED") then "RUNNING"
        elif any($checks | group_by(.name)[] | max_by(.startedAt);
          .conclusion | IN("FAILURE", "CANCELLED", "TIMED_OUT"))
        then "FAILED"
        else .mergeStateStatus end')
  case $state in
  CLEAN)
    gh pr merge "$number" --repo "$repository" --squash --match-head-commit "$commit"
    echo "Merged $title"
    exit 0
    ;;
  FAILED)
    echo "::error::A check of https://github.com/$repository/pull/$number failed."
    exit 1
    ;;
  BEHIND | DIRTY)
    echo "::error::Another version was published in the meantime. Rerun this job."
    exit 1
    ;;
  esac
  sleep "${DELAY:-10}"
done
echo "::error::https://github.com/$repository/pull/$number cannot be merged yet." \
  "Resolve its open conversations, then rerun this job."
exit 1
