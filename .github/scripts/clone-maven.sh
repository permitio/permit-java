#!/usr/bin/env bash
set -euo pipefail

# Get the version list and, if it is published, the files of this version from permitio/maven.
target=$RUNNER_TEMP/maven
git clone --quiet --depth 1 --filter=blob:none --no-checkout \
  "${MAVEN_GIT_URL:-https://github.com/permitio/maven.git}" "$target"
git -C "$target" sparse-checkout set "public/io/permit/$ARTIFACT_ID/$RELEASE_VERSION"
git -C "$target" checkout --quiet
