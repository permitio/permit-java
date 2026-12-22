#!/usr/bin/env bash
set -euo pipefail

# Use the SDK as a new Gradle and a new Maven project would, on the oldest supported Java.
repository=${1:?Usage: consumer.sh REPOSITORY_URL}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
java=$(bash "$scripts/release-line.sh" java)
package=$(bash "$scripts/release-line.sh" package)
java_home_variable=JAVA_HOME_${java}_X64
oldest_java=${!java_home_variable:?Install Java $java with setup-java}
jar=io/permit/$ARTIFACT_ID/$RELEASE_VERSION/$ARTIFACT_ID-$RELEASE_VERSION.jar
expected=$(awk -v path="$jar" '$2 == path {print $1}' "$RUNNER_TEMP/staged/SHA256SUMS")
: "${expected:?The staged manifest does not list the JAR}"

project=$(mktemp -d "$RUNNER_TEMP/consumer.XXXXXXXX")
cp "$scripts"/consumer/* "$project/"
mkdir -p "$project/src/main/java"
cat >"$project/src/main/java/Consumer.java" <<JAVA
import $package.Permit;

public final class Consumer {
    public static void main(String[] args) {
        // Listing the methods loads every type in their signatures, including dependencies.
        if (Permit.class.getMethods().length == 0 || Permit.class.getConstructors().length == 0) {
            throw new IllegalStateException("The SDK has no public API");
        }
        System.out.println("Loaded " + Permit.class.getName() + " on Java "
            + System.getProperty("java.version"));
    }
}
JAVA
cd "$project"

run_consumer() {
  local tool=$1 classpath=$2 entry actual
  entry=$(tr ':' '\n' <<<"$classpath" | grep -F "/$ARTIFACT_ID-$RELEASE_VERSION.jar")
  actual=$(sha256sum "$entry" | cut -d ' ' -f 1)
  if [[ $actual != "$expected" ]]; then
    echo "::error::$tool resolved a JAR with other bytes than the staged one."
    exit 1
  fi
  echo "$tool resolved io.permit:$ARTIFACT_ID:$RELEASE_VERSION from $repository"
  "$oldest_java/bin/java" -cp "$classpath" Consumer
}

GRADLE_USER_HOME="$project/gradle-home" "$scripts/../../gradlew" --no-daemon --warning-mode fail \
  --project-dir "$project" -Prepository="$repository" -Partifact="$ARTIFACT_ID" \
  -PsdkVersion="$RELEASE_VERSION" -Pjava="$java" classes classpath
run_consumer Gradle "$(<classpath.txt)"

JAVA_HOME=$oldest_java "$RUNNER_TEMP/maven/bin/mvn" --batch-mode --no-transfer-progress \
  --strict-checksums -Dmaven.repo.local="$project/maven-home" -Drepository="$repository" \
  -Dartifact="$ARTIFACT_ID" -Drelease="$RELEASE_VERSION" \
  -Dmaven.compiler.source="${java/#8/1.8}" -Dmaven.compiler.target="${java/#8/1.8}" \
  compile dependency:build-classpath -Dmdep.outputFile="$project/maven-classpath.txt"
run_consumer Maven "$project/target/classes:$(<maven-classpath.txt)"
