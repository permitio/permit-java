#!/usr/bin/env bash
set -euo pipefail

shopt -s nullglob
tests=(build/test-results/test/TEST-*.xml)
if ((${#tests[@]} == 0)); then
  echo "::error::No JUnit test reports found."
  exit 1
fi
for file in "${tests[@]}"; do
  if ! yq -p=xml -o=json '.testsuite' "$file" |
    jq -e '(.["+@tests"]|tonumber) > 0 and .["+@skipped"] == "0"
      and .["+@failures"] == "0" and .["+@errors"] == "0"' >/dev/null; then
    echo "::error::Missing, failed or skipped tests in $file."
    exit 1
  fi
done

coverage=build/reports/jacoco/test/jacocoTestReport.xml
lines="$RUNNER_TEMP/java-lines.txt"
yq -p=xml -o=json '.report.package' "$coverage" |
  jq -r '[.]|flatten[]|.["+@name"] as $pkg|[.sourcefile]|flatten[]|.["+@name"] as $file
    | [.line]|flatten[]|select(. != null)
    | "\($pkg)/\($file):\(.["+@nr"]) \(.["+@ci"]|tonumber)"' >"$lines"
if ! awk '$2 > 0 {covered++} END {exit !covered}' "$lines"; then
  echo "::error::Missing JaCoCo line coverage."
  exit 1
fi
if [[ ${GITHUB_EVENT_NAME:-} != pull_request ]]; then exit 0; fi
if [[ ! $COVERAGE_BASE =~ ^[0-9a-f]{40}$ ]]; then
  echo "::error::Missing PR base for changed-line coverage."
  exit 1
fi
changes="$RUNNER_TEMP/changed-lines.txt"
# A formatter can rewrap hundreds of lines. Count additions at Java token boundaries.
# If a deletion makes the porcelain line markers ambiguous, count the entire new hunk.
git diff --no-prefix --ignore-all-space --unified=0 --word-diff=porcelain \
  --word-diff-regex='[[:alnum:]_]+|[^[:space:]]' "$COVERAGE_BASE" -- \
  'src/main/java/*.java' ':!src/main/java/io/permit/sdk/openapi/models/**' |
  awk 'function flush() {
         for (i=0; i<count; i++)
           if (seen!=count || touched[i]) print file ":" (first+i)
         delete touched
         seen=0; count=0
       }
       /^\+\+\+ src\/main\/java\// {flush(); sub(/^\+\+\+ src\/main\/java\//,""); file=$0; next}
       /^@@ / {
         flush()
         count=split(substr($3,2),range,",")==1 ? 1 : range[2]
         first=range[1]
         next
       }
       /^\+/ {touched[seen]=1}
       /^~/ {seen++}
       END {flush()}' >"$changes"
if [[ ! -s $changes ]]; then exit 0; fi
awk 'NR==FNR {changed[$1]; next}
     $1 in changed {hits[$1]+=$2}
     END {
       for (line in hits) {
         total++
         if (hits[line]>0) covered++
       }
       printf "%d/%d changed executable lines covered\n", covered, total
       if (100*covered < 80*total) {
         print "::error::Cover at least 80% of changed executable SDK lines."
         exit 1
       }
     }' "$changes" "$lines"
