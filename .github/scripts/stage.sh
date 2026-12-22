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

# Include the resolved runtime graph, excluding build-only and test-only tools.
serial=$(node -p 'crypto.randomUUID()')
jq -Rse --arg version "$version" --arg serial "urn:uuid:$serial" --arg artifact "$artifact" '
  [split("\n")[] | split("=")
    | select(length == 2 and (.[1] | split(",") | index("runtimeClasspath")))
    | .[0] | split(":") | select(length == 3)
    | {type:"library",group:.[0],name:.[1],version:.[2],
       purl:"pkg:maven/\(.[0])/\(.[1])@\(.[2])"}]
  | select(length > 0)
  | {bomFormat:"CycloneDX", specVersion:"1.6", serialNumber:$serial, version:1,
    metadata:{component:{type:"library",group:"io.permit",name:$artifact,version:$version}},
    components:.}
' gradle.lockfile >"$output/sbom.json"
(
  cd "$output"
  sha256sum "$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} sbom.json >SHA256SUMS
)
digest=$(sha256sum "$output/SHA256SUMS" | cut -d ' ' -f 1)
echo "digest=$digest" >>"${GITHUB_OUTPUT:-/dev/null}"
