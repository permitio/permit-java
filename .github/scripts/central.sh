#!/usr/bin/env bash
set -euo pipefail

: "${MAVEN_CENTRAL_USERNAME:?Configure the Central Portal username}"
: "${MAVEN_CENTRAL_PASSWORD:?Configure the Central Portal password}"
api=https://central.sonatype.com/api/v1/publisher
token=$(printf '%s:%s' "$MAVEN_CENTRAL_USERNAME" "$MAVEN_CENTRAL_PASSWORD" | base64 | tr -d '\n')
unset MAVEN_CENTRAL_USERNAME MAVEN_CENTRAL_PASSWORD
central_request() {
  printf 'Authorization: Bearer %s\n' "$token" |
    curl --proto '=https' --fail --silent --show-error --max-time 120 --header @- "$@"
}
deployment=$(central_request --form "bundle=@$RUNNER_TEMP/central.zip" \
  "$api/upload?publishingType=AUTOMATIC")
if [[ ! $deployment =~ ^[a-fA-F0-9-]{36}$ ]]; then
  echo "::error::Central returned an invalid deployment ID."
  exit 1
fi
echo "Central deployment $deployment"
for ((attempt = 0; attempt < 100; attempt++)); do
  state=$(central_request --request POST "$api/status?id=$deployment" | jq -er '.deploymentState')
  case $state in
  PUBLISHED) exit 0 ;;
  PENDING | VALIDATING | VALIDATED | PUBLISHING) sleep 15 ;;
  *)
    echo "::error::Central rejected the release. Review deployment $deployment."
    exit 1
    ;;
  esac
done
echo "::error::Check deployment $deployment before retrying. Central publication timed out."
exit 1
