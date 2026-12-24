#!/usr/bin/env bash
set -euo pipefail

# Print one fact about the SDK line in this checkout. 2.x and 3.x differ only here.
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
root=${RELEASE_ROOT:-$root}
artifact=$(sed -n "s/^rootProject\.name = '\([a-z-]*\)'\$/\1/p" "$root/settings.gradle")
version=$(sed -n "s/.*getOrElse('\([0-9.]*\)-local').*/\1/p" "$root/build.gradle")
if [[ ! $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "::error::build.gradle must declare a default version such as 1.2.3-local." >&2
  exit 1
fi
major=${version%%.*}
case $artifact in
permit-sdk-java)
  package=io.permit.sdk
  java=8
  supported=$((major == 2))
  ;;
permit-java)
  package=io.permit.client
  java=17
  supported=$((major >= 3))
  ;;
*)
  echo "::error::settings.gradle names an unknown artifact '$artifact'." >&2
  exit 1
  ;;
esac
if [[ $supported == 0 ]]; then
  echo "::error::$artifact does not publish $major.x versions." >&2
  exit 1
fi
case ${1:-} in
artifact) echo "$artifact" ;;
version) echo "$version" ;;
package) echo "$package" ;;
java) echo "$java" ;;
*)
  echo "Usage: release-line.sh artifact|version|package|java" >&2
  exit 2
  ;;
esac
