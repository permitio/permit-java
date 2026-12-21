#!/usr/bin/env bash
set -euo pipefail

shopt -s nullglob
archives=(build/staging/io/permit/permit-sdk-java/*)
versions=()
for entry in "${archives[@]}"; do
  if [[ -d $entry ]]; then versions+=("$entry"); fi
done
if ((${#versions[@]} != 1)); then
  echo "::error::Expected one staged io.permit:permit-sdk-java publication." >&2
  exit 1
fi
directory=${versions[0]}
version=${directory##*/}
if [[ $version != "${RELEASE_TAG:-2.2.5-local}" ]]; then
  echo "::error::The publication version does not match the build." >&2
  exit 1
fi

output="$RUNNER_TEMP/candidate"
mkdir -p "$output"
stem=permit-sdk-java-$version
cp "$directory/$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} "$output/"
yq -p=xml -o=json '.project' "$output/$stem.pom" |
  jq -e --arg version "$version" '.groupId == "io.permit" and .artifactId == "permit-sdk-java"
    and .version == $version and (.dependencies.dependency | length > 0)' >/dev/null
jq -e --arg version "$version" '.component.group == "io.permit"
  and .component.module == "permit-sdk-java" and .component.version == $version' \
  "$output/$stem.module" >/dev/null
unzip -p "$output/$stem.jar" io/permit/sdk/Permit.class >/dev/null
unzip -p "$output/$stem-sources.jar" io/permit/sdk/Permit.java >/dev/null
unzip -p "$output/$stem-javadoc.jar" index.html >/dev/null
test -s build/docs/javadoc/index.html

# Include the resolved runtime graph, excluding build-only and test-only tools.
serial=$(node -p 'crypto.randomUUID()')
jq -Rse --arg version "$version" --arg serial "urn:uuid:$serial" '
  [split("\n")[] | split("=")
    | select(length == 2 and (.[1] | split(",") | index("runtimeClasspath")))
    | .[0] | split(":") | select(length == 3)
    | {type:"library",group:.[0],name:.[1],version:.[2],
       purl:"pkg:maven/\(.[0])/\(.[1])@\(.[2])"}]
  | select(length > 0)
  | {bomFormat:"CycloneDX", specVersion:"1.6", serialNumber:$serial, version:1,
    metadata:{component:{type:"library",group:"io.permit",name:"permit-sdk-java",version:$version}},
    components:.}
' gradle.lockfile >"$output/sbom.json"
(
  cd "$output"
  sha256sum "$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} sbom.json >SHA256SUMS
)
