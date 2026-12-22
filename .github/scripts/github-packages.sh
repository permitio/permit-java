#!/usr/bin/env bash
set -euo pipefail

: "${GITHUB_TOKEN:?GitHub Packages requires the workflow token}"
registry=${GITHUB_PACKAGES_URL:-https://maven.pkg.github.com/permitio/permit-java}
cd "$RUNNER_TEMP/candidate"
stem=$ARTIFACT_ID-$RELEASE_VERSION
files=("$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module})
auth=$(printf '%s:%s' "$GITHUB_ACTOR" "$GITHUB_TOKEN" | base64 | tr -d '\n')

# Count the files already in the registry. Other bytes under this version are fatal.
count_published() {
  local file status
  published=0
  for file in "${files[@]}"; do
    status=$(printf 'Authorization: Basic %s\n' "$auth" |
      curl --silent --show-error --location --max-time 60 --retry 3 --header @- \
        --output "$RUNNER_TEMP/published" --write-out '%{http_code}' \
        "$registry/io/permit/$ARTIFACT_ID/$RELEASE_VERSION/$file")
    case $status in
    200)
      if ! cmp "$file" "$RUNNER_TEMP/published"; then
        echo "::error::GitHub Packages already has different bytes for $file."
        exit 1
      fi
      published=$((published + 1))
      ;;
    404) ;;
    *)
      echo "::error::GitHub Packages answered $status for $file."
      exit 1
      ;;
    esac
  done
}

count_published
if ((published == ${#files[@]})); then
  echo "GitHub Packages already has these files."
  exit 0
fi
if ((published > 0)); then
  echo "::error::GitHub Packages has part of $stem. Ask an admin to delete it, then rerun."
  exit 1
fi
# setup-java provides the github server entry. Maven reads the token from the environment.
"$RUNNER_TEMP/maven/bin/mvn" --batch-mode --no-transfer-progress \
  org.apache.maven.plugins:maven-deploy-plugin:3.2.0:deploy-file \
  -DrepositoryId=github -Durl="$registry" \
  -Dfile="$stem.jar" -DpomFile="$stem.pom" \
  -Dfiles="$stem.module,$stem-sources.jar,$stem-javadoc.jar" \
  -Dtypes=module,jar,jar -Dclassifiers=,sources,javadoc
for ((attempt = 0; attempt < 10; attempt++)); do
  count_published
  if ((published == ${#files[@]})); then exit 0; fi
  sleep 15
done
echo "::error::GitHub Packages does not serve all the uploaded files."
exit 1
