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
expected=$(awk -v path="$jar" '$2 == path {print $1}' "$RUNNER_TEMP/signed/SHA256SUMS")
: "${expected:?The signed manifest does not list the JAR}"

project=$(mktemp -d "$RUNNER_TEMP/consumer.XXXXXXXX")
cp "$scripts"/consumer/* "$project/"
mkdir -p "$project/src/main/java"
cat >"$project/src/main/java/Consumer.java" <<JAVA
import $package.Permit;

public final class Consumer {
    public static void main(String[] args) {
        // Listing them loads every type in their signatures, including dependencies. Permit has
        // no public constructor in 3.x.
        int constructors = Permit.class.getConstructors().length;
        int methods = 0;
        for (java.lang.reflect.Method method : Permit.class.getMethods()) {
            if (method.getDeclaringClass() == Permit.class) methods++;
        }
        if (methods == 0) throw new IllegalStateException("The SDK has no public API");
        System.out.println("Loaded " + Permit.class.getName() + " with " + methods + " methods and "
            + constructors + " constructors on Java " + System.getProperty("java.version"));
    }
}
JAVA
cd "$project"

check_jar() {
  local project_name=$1 classpath=$2 entry actual
  entry=$(tr ':' '\n' <<<"$classpath" | grep -F "/$ARTIFACT_ID-$RELEASE_VERSION.jar")
  actual=$(sha256sum "$entry" | cut -d ' ' -f 1)
  if [[ $actual != "$expected" ]]; then
    echo "::error::$project_name resolved a JAR with other bytes than the signed one."
    exit 1
  fi
  echo "$project_name resolved io.permit:$ARTIFACT_ID:$RELEASE_VERSION from $repository"
}

run_gradle() {
  GRADLE_USER_HOME="$project/gradle-home" "$scripts/../../gradlew" --no-daemon \
    --warning-mode fail -Prepository="$repository" -Partifact="$ARTIFACT_ID" \
    -PsdkVersion="$RELEASE_VERSION" "$@" classes classpath
}

run_maven() {
  local output=$1
  shift
  JAVA_HOME=$oldest_java "$RUNNER_TEMP/maven/bin/mvn" --batch-mode --no-transfer-progress \
    --strict-checksums -Dmaven.repo.local="$project/maven-home" -Drepository="$repository" \
    -Dartifact="$ARTIFACT_ID" -Drelease="$RELEASE_VERSION" "$@" \
    compile dependency:build-classpath -Dmdep.outputFile="$output"
}

run_gradle --project-dir "$project" -Pjava="$java"
check_jar Gradle "$(<classpath.txt)"
"$oldest_java/bin/java" -cp "$(<classpath.txt)" Consumer

run_maven "$project/maven-classpath.txt" \
  -Dmaven.compiler.source="${java/#8/1.8}" -Dmaven.compiler.target="${java/#8/1.8}"
maven_classpath="$project/target/classes:$(<maven-classpath.txt)"
check_jar Maven "$maven_classpath"
"$oldest_java/bin/java" -cp "$maven_classpath" Consumer

# 2.x has another API.
if ((java < 17)); then exit 0; fi

# Applications that check a permission. Spring Boot replaces the version of Gson that a library
# asks for with its own: 2.9.1, 2.11.0 and 2.14.0 in these versions.
spring_boots=(3.0.13 3.4.13 4.2.1)
check=$project/check
cp -R "$scripts/consumer-check" "$check"
cd "$check"
mkdir "${spring_boots[@]/#/spring-boot-}"

check_with_spring_boot() {
  local tool=$1 version=$2 classpath=$3 gson
  check_jar "$tool with Spring Boot $version" "$classpath"
  gson=$(tr ':' '\n' <<<"$classpath" | grep -o '/gson-[0-9.]*\.jar$')
  echo "The application uses ${gson#/}"
  "$oldest_java/bin/java" -cp "$classpath" example.App
}

run_gradle --project-dir "$check" -PspringBoots="$(IFS=, && echo "${spring_boots[*]}")"
check_jar Kotlin "$(<kotlin.txt)"
"$oldest_java/bin/java" -cp "$(<kotlin.txt)" example.App
check_jar 'The module' "$(<module.txt)"
"$oldest_java/bin/java" --module-path "$(<module.txt)" --module example.app/example.App

for version in "${spring_boots[@]}"; do
  check_with_spring_boot Gradle "$version" "$(<"spring-boot-$version.txt")"
  run_maven "$check/maven-$version.txt" -DspringBoot="$version"
  check_with_spring_boot Maven "$version" \
    "$check/target-$version/classes:$(<"maven-$version.txt")"
done
