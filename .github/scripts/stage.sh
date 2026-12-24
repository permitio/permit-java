#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
artifact=$(bash "$scripts/release-line.sh" artifact)
declared=$(bash "$scripts/release-line.sh" version)
package=$(bash "$scripts/release-line.sh" package)
classes=${package//.//}
shopt -s nullglob
archives=("build/staging/io/permit/$artifact"/*)
versions=()
for entry in "${archives[@]}"; do
  if [[ -d $entry ]]; then versions+=("$entry"); fi
done
if ((${#versions[@]} != 1)); then
  echo "::error::Expected one staged io.permit:$artifact publication." >&2
  exit 1
fi
directory=${versions[0]}
version=${directory##*/}
if [[ $version != "${RELEASE_VERSION:-$declared-local}" ]]; then
  echo "::error::The publication version does not match the build." >&2
  exit 1
fi

output="$RUNNER_TEMP/candidate"
mkdir -p "$output"
stem=$artifact-$version
cp "$directory/$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} "$output/"
yq -p=xml -o=json '.project' "$output/$stem.pom" |
  jq -e --arg version "$version" --arg artifact "$artifact" '.groupId == "io.permit"
    and .artifactId == $artifact and .version == $version
    and (.dependencies.dependency | length > 0)' >/dev/null
jq -e --arg version "$version" --arg artifact "$artifact" '.component.group == "io.permit"
  and .component.module == $artifact and .component.version == $version' \
  "$output/$stem.module" >/dev/null
unzip -p "$output/$stem.jar" "$classes/Permit.class" >/dev/null
unzip -p "$output/$stem-sources.jar" "$classes/Permit.java" >/dev/null
unzip -p "$output/$stem-javadoc.jar" index.html >/dev/null
test -s build/docs/javadoc/index.html

bash "$scripts/sbom.sh" "$artifact" "$version" gradle.lockfile >"$output/sbom.json"
(
  cd "$output"
  sha256sum "$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} sbom.json >SHA256SUMS
)
digest=$(sha256sum "$output/SHA256SUMS" | cut -d ' ' -f 1)
echo "digest=$digest" >>"${GITHUB_OUTPUT:-/dev/null}"
