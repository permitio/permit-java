#!/usr/bin/env bash
set -euo pipefail

cd "$RUNNER_TEMP/candidate"
sha256sum --check SHA256SUMS
central=https://repo.maven.apache.org/maven2
github=https://maven.pkg.github.com/permitio/permit-java
path="io/permit/permit-sdk-java/$RELEASE_TAG"
auth=$(printf '%s:%s' "$GITHUB_ACTOR" "$GH_TOKEN" | base64 | tr -d '\n')
download() {
  curl --proto '=https' --fail --silent --show-error --max-time 30 \
    --retry 25 --retry-delay 20 --retry-all-errors --output "$RUNNER_TEMP/published" "$@"
}
for file in *.jar *.pom *.module; do
  download "$central/$path/$file"
  cmp "$file" "$RUNNER_TEMP/published"
  printf 'Authorization: Basic %s\n' "$auth" | download --header @- "$github/$path/$file"
  cmp "$file" "$RUNNER_TEMP/published"
done
for file in *.jar; do
  gh attestation verify "$file" --repo "$GITHUB_REPOSITORY" --source-digest "$GITHUB_SHA"
  gh attestation verify "$file" --repo "$GITHUB_REPOSITORY" --source-digest "$GITHUB_SHA" \
    --predicate-type https://cyclonedx.org/bom
done
