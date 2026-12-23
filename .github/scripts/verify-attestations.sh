#!/usr/bin/env bash
set -euo pipefail

cd "$RUNNER_TEMP/signed/io/permit/$ARTIFACT_ID/$RELEASE_VERSION"
verify() {
  gh attestation verify "$@" --repo "$GITHUB_REPOSITORY" --source-digest "$GITHUB_SHA" \
    --signer-workflow "$GITHUB_REPOSITORY/.github/workflows/publish.yaml"
}
for file in *.jar *.pom *.module *.asc; do
  verify "$file"
done
for file in *.jar; do
  verify "$file" --predicate-type https://cyclonedx.org/bom
done
