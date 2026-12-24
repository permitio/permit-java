#!/usr/bin/env bash
set -euo pipefail

# Print the SBOM of the SDK. It names the libraries that an application gets with the SDK, and the
# libraries that the JAR has a copy of. It leaves out the tools of the build and the tests.
artifact=${1:?Usage: sbom.sh ARTIFACT VERSION LOCKFILE}
version=${2:?Usage: sbom.sh ARTIFACT VERSION LOCKFILE}
lockfile=${3:?Usage: sbom.sh ARTIFACT VERSION LOCKFILE}
serial=$(node -p 'crypto.randomUUID()')
jq -Rse --arg version "$version" --arg serial "urn:uuid:$serial" --arg artifact "$artifact" '
  [split("\n")[] | split("=")
    | select(length == 2 and
        (.[1] | split(",") | index("runtimeClasspath") or index("bundled")))
    | .[0] | split(":") | select(length == 3)
    | {type:"library",group:.[0],name:.[1],version:.[2],
       purl:"pkg:maven/\(.[0])/\(.[1])@\(.[2])"}]
  | select(length > 0)
  | {bomFormat:"CycloneDX", specVersion:"1.6", serialNumber:$serial, version:1,
    metadata:{component:{type:"library",group:"io.permit",name:$artifact,version:$version}},
    components:.}
' "$lockfile"
