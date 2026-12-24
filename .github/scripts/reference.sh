#!/usr/bin/env bash
set -euo pipefail

# Unpack the Javadoc of the newest final version, as published, into $RUNNER_TEMP/reference.
artifact=permit-java
source=https://maven.permit.io/io/permit/$artifact
download() {
  curl --fail --silent --show-error --proto '=https' --retry 3 --max-time 90 --output "$2" "$1"
}

metadata=$RUNNER_TEMP/maven-metadata.xml
download "$source/maven-metadata.xml" "$metadata"
version=$(sed -n 's|^ *<release>\([0-9.]*\)</release>$|\1|p' "$metadata")
if [[ ! $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "::error::$source has no final version."
  exit 1
fi

jar=$RUNNER_TEMP/$artifact-$version-javadoc.jar
download "$source/$version/${jar##*/}" "$jar"
gh attestation verify "$jar" --repo "$GITHUB_REPOSITORY" --source-ref "refs/tags/$version" \
  --signer-workflow "$GITHUB_REPOSITORY/.github/workflows/publish.yaml"
unzip -q "$jar" -x 'META-INF/*' -d "$RUNNER_TEMP/reference"
test -s "$RUNNER_TEMP/reference/index.html"
echo "Unpacked the Javadoc of io.permit:$artifact:$version"
