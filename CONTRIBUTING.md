# Contributing to the Permit.io Java SDK

Use JDK 25 and the checked-in Gradle wrapper. Set `JAVA_HOME` to the JDK installation.
Run the commands below from the repository root. On Windows use `gradlew.bat` in place
of `./gradlew`.

## First build

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
```

The build compiles the SDK and examples for Java 8, runs local tests and formatting checks,
and generates Javadoc and the JaCoCo report. The `stage` task writes unsigned files under
`build/staging/io/permit/permit-sdk-java/` for inspection. It does not publish them.

For a shorter development cycle, run the checks related to your change.

```sh
./gradlew format
./gradlew formatCheck
./gradlew test
./gradlew test --tests 'io.permit.sdk.examples.*'
./gradlew javadoc
```

Open `build/docs/javadoc/index.html` to review the API. Keep Javadoc on public methods in
sync with the implementation. Document checked exceptions, side effects and the behavior
of denied requests. The build validates existing Javadoc and treats warnings as errors.

## Code and tests

| Directory                                       | Contents                                      |
| ----------------------------------------------- | --------------------------------------------- |
| `src/main/java/io/permit/sdk`                   | Client entry point, context and configuration |
| `src/main/java/io/permit/sdk/enforcement`       | PDP checks, users and resources               |
| `src/main/java/io/permit/sdk/api`               | Management API clients                        |
| `src/main/java/io/permit/sdk/openapi/models`    | Generated API models                          |
| `examples/src/main/java/io/permit/sdk/examples` | Runnable examples outside the library JAR     |
| `src/test/java`                                 | JUnit tests                                   |

Use local HTTP fixtures for API and PDP tests. The default test task needs no credentials.
Cover successful requests, denials, missing inputs and service errors. Include a regression
test for bug fixes.

The optional `./gradlew integrationTest` task uses `PDP_API_KEY` and can modify a real
Permit environment. Use only a dedicated disposable environment with its own PDP.
The [interactive examples](README.md#run-the-examples) use `PERMIT_API_KEY` separately.

## Update OpenAPI models

Use the OpenAPI Generator CLI with the Java generator and [configuration](openapi-config.json).
The generation task reads the public Permit schema over HTTPS. Run it only when updating
models. Review `build/generated/openapi/` before copying the required changes into
`src/main/java/io/permit/sdk/openapi/models/`.

```sh
make generate-openapi
```

Run the tests and Javadoc checks after applying changes. The `make clean-openapi` target
removes the generated workspace. Review any local work there first. For separate JSON Schema
snapshots, install `openapi2jsonschema` and run `make generate-jsonschema`. Review
`build/generated/schemas/` before copying changes into `schemas/`.

## Review dependency updates

Gradle uses strict dependency locking and verifies artifact checksums. Review the changed
coordinates in `gradle.lockfile` and the checksums in `gradle/verification-metadata.xml`.
Verify each new checksum against a trusted source before committing it. Keep the wrapper
JAR and distribution checksum in sync when updating Gradle.

Run OSV-Scanner v2 against the Gradle lockfile to check for known vulnerabilities.

```sh
osv-scanner scan source --lockfile gradle.lockfile --all-packages --format json
```

## Workflow tools and Git hooks

Install the Node.js and pnpm versions in [package.json](package.json).
The private root package manages tools for `.github/scripts`. Dependabot updates the
lockfile at the root. Keep `@types/node` on the same major as the Node.js runtime.
The workflow tests use Bash and `jq`. Run the hooks from the repository root.

```sh
pnpm audit --audit-level=low
pnpm install --frozen-lockfile --ignore-scripts
pnpm exec prek install
pnpm exec prek run --all-files
pnpm test
```

The hooks check formatting, types, spelling, workflow security, secrets and lockfile
consistency. Each week the security workflow checks OSV, pnpm dependencies, Git history and
the Dependabot queue. Run `node .github/scripts/slack-previews.ts` to render notification
fixtures locally with a mock webhook. Previews stay in `.github/scripts/slack-previews/`.

## Pull requests

Target `master` and describe the behavior change, compatibility impact and test results.
Update the [README](README.md) and examples with public API changes. Use the
[security policy](SECURITY.md) for private reports. See [Publishing](PUBLISHING.md)
for the maintainer workflow. A merge into `master` does not publish packages.
