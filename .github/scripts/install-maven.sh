#!/usr/bin/env bash
set -euo pipefail

version=3.9.16
digest=831a8591fe20c8243b1dbe7d71e3244f31d1665b0804b2e825e38cbbe5ce0caf
digest+=b8338851f90780735568773e0a6cd07bbec107cda0b896b008b861075358b6f6
source=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven
cd "$RUNNER_TEMP"
curl --fail --silent --show-error --proto '=https' --retry 3 --max-time 90 \
  "$source/$version/apache-maven-$version-bin.tar.gz" --output maven.tar.gz
printf '%s  maven.tar.gz\n' "$digest" | shasum -a 512 --check
mkdir maven
tar -xzf maven.tar.gz --strip-components=1 -C maven
