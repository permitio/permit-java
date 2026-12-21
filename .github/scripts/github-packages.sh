#!/usr/bin/env bash
set -euo pipefail

: "${GITHUB_TOKEN:?GitHub Packages requires the workflow token}"
cd "$RUNNER_TEMP/candidate"
sha256sum --check SHA256SUMS
stem=permit-sdk-java-$RELEASE_TAG
# setup-java provides the github server entry. Maven reads the token from the environment.
"$RUNNER_TEMP/maven/bin/mvn" --batch-mode --no-transfer-progress \
  org.apache.maven.plugins:maven-deploy-plugin:3.2.0:deploy-file \
  -DrepositoryId=github -Durl=https://maven.pkg.github.com/permitio/permit-java \
  -Dfile="$stem.jar" -DpomFile="$stem.pom" \
  -Dfiles="$stem.module,$stem-sources.jar,$stem-javadoc.jar" \
  -Dtypes=module,jar,jar -Dclassifiers=,sources,javadoc
