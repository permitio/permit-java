#!/usr/bin/env bash
# Fails unless the live tests ran: every scenario class of the source tree, or for the cloud PDP
# every class without ContainerPdp in its name, has a report with a test, and no test was skipped.
set -euo pipefail

leg=${1:?Pass the leg.}
sources=src/test/java/io/permit/client/live
reports=build/test-results/liveTest
shopt -s nullglob
expected=0
for source in "$sources"/*Scenarios.java; do
  class=$(basename "$source" .java)
  if [[ $leg == cloud && $class == *ContainerPdp* ]]; then continue; fi
  expected=$((expected + 1))
  report="$reports/TEST-io.permit.client.live.$class.xml"
  if [[ ! -f $report ]]; then
    echo "::error::The live tests did not run $class."
    exit 1
  fi
  if ! yq -p=xml -o=json '.testsuite' "$report" |
    jq -e '(.["+@tests"]|tonumber) > 0 and .["+@skipped"] == "0"
      and .["+@failures"] == "0" and .["+@errors"] == "0"' >/dev/null; then
    echo "::error::$class has missing, failed or skipped scenarios."
    exit 1
  fi
done
if ((expected == 0)); then
  echo "::error::There are no live scenarios to run."
  exit 1
fi
echo "All $expected scenario classes ran."
