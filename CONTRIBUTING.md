# Contributing to the Permit.io Java SDK

Use JDK 25 and the checked-in Gradle wrapper. Set `JAVA_HOME` to the JDK installation.
Run the commands below from the repository root. On Windows use `gradlew.bat` in place
of `./gradlew`.

## First build

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
```

The build compiles the SDK for Java 17, runs local tests and formatting checks,
and generates Javadoc and the JaCoCo report. The `stage` task writes unsigned files under
`build/staging/io/permit/` for inspection. It does not publish them.

For a shorter development cycle, run the checks related to your change.

```sh
./gradlew format
./gradlew formatCheck
./gradlew test
./gradlew :test --tests 'io.permit.client.PermitTest'
./gradlew testJar
./gradlew test -PtestJava=17
./gradlew updateApiSnapshot
./gradlew javadoc
```

CI runs the tests on Java 17, 21 and 25. `-PtestJava` selects another JDK that is installed on
your machine. `testJar` runs the same tests against the JAR in place of the class folders.

Error Prone and NullAway check the code, and the compiler rejects missing Javadoc. `check`
fails when the public API differs from `api/permit-java.txt`. The file has the parameter names
too, because two texts can change places without a compiler error. Run `updateApiSnapshot`
after an intended change, and review the diff of that file.

Open `build/docs/javadoc/index.html` to review the API. Keep Javadoc on public methods in
sync with the implementation. Document the exceptions that a caller can act on, and side effects.
The build treats Javadoc warnings as errors.

## Code and tests

| Directory                                 | Contents                                    |
| ----------------------------------------- | ------------------------------------------- |
| `src/main/java/io/permit/client`          | The client and its services                 |
| `src/main/java/io/permit/client/model`    | API models, most of them generated          |
| `src/main/java/io/permit/client/internal` | Implementation, which the module hides      |
| `src/test/java`                           | JUnit tests                                 |
| `strict-nullness`                         | An application that checks strict nullness  |
| `tools/src/main/java`                     | Build tools outside the library JAR         |
| [`api-specs`](api-specs/README.md)        | Pinned API specs and the operation registry |
| `docs`                                    | Guides                                      |

To add a method for an operation of the API, follow
[Add an API operation](docs/adding-operations.md).

Use local HTTP fixtures for API and PDP tests. The default test task needs no credentials.
Cover successful requests, denials, missing inputs and service errors. Include a regression
test for bug fixes.

## Examples in the docs

`ReadmeTest` and `example.DocumentAccess` hold the Java code of the README, and the test runs it
against a local server. It fails when the README shows code that neither of them has. Change them
together.

Each service has a short program in `src/test/java/example`, such as `UsersExample` for
`UsersService`. The Javadoc of the service and the README link it. `ExamplesTest` runs each one
against `StandIn` and compares what it prints with the comment `// Output:` at its end. If a program
needs data, create it in `ExamplesTest`, and say in the Javadoc of the program what it needs.

## Live tests

The classes `*Scenarios` in `src/test/java/io/permit/client/live` call the 3.x client the way an
application does. `./gradlew test` runs them against `StandIn`, a server in memory that takes the
shape of requests and replies from the pinned spec. This shows that a scenario can pass, and not
that Permit behaves this way.

CI runs the same classes against Permit. Each job creates an environment of its own, and deletes it
at the end, also after a failure:

| Job           | PDP                                             | If it fails      |
| ------------- | ----------------------------------------------- | ---------------- |
| `live`        | The image that `api-specs/specs/sources.json` pins | `CI` fails       |
| `live-newest` | `permitio/pdp-v2:latest`                        | `CI` only warns  |
| `live-cloud`  | The cloud PDP                                   | `CI` only warns  |

A job also fails if a scenario class did not run, had no test or skipped one, or if there is no
scenario at all. The job with the cloud PDP leaves out the classes with `ContainerPdp` in their name.

### Add a scenario

`LiveCoverageTest` fails for a public method that sends a request and that no scenario calls. Add
the call to a class `*Scenarios`:

- All scenarios of a run share one environment, so use keys that no other scenario has. Nothing needs
  to be deleted at the end. Start the key of a new environment with `LIVE.key + "-"`, so that CI
  deletes it too.
- A PDP gets new data after a while. Use `LIVE.await` for a decision that only this data allows,
  before you check a denial.
- Teach `StandIn` a reply only if creating, reading, changing and deleting by key is not enough.
- Never print an API key, a token or a whole reply that holds one.

If CI cannot call the method, add a line to
`src/test/resources/io/permit/client/live/local-only.txt`. Its header explains the reasons.

### Run them against Permit

You need Docker, Node.js and a project-level API key that can create environments. Never use a
project that holds real data. The file that `GITHUB_ENV` names holds the API key of the new
environment, so delete it afterwards.

```sh
export PERMIT_LIVE_API_URL=https://api.permit.io PERMIT_LIVE_PROJECT_KEY=...
export GITHUB_RUN_ID=<a number of your own> GITHUB_RUN_ATTEMPT=1 GITHUB_ENV="$(mktemp)"
export GITHUB_STEP_SUMMARY=/dev/null
node .github/scripts/scratch-env.ts create local
set -a && . "$GITHUB_ENV" && set +a
PDP_IMAGE=permitio/pdp-v2:<tag> bash .github/scripts/pdp.sh up
./gradlew liveTest
bash .github/scripts/pdp.sh down
node .github/scripts/scratch-env.ts delete
```

### Pull requests from forks and Dependabot

Their runs get no secrets, so the live tests are skipped and `CI` fails. Nothing merges without them:

- For a fork, a maintainer reviews the commits, moves them to a branch of this repository and opens a
  pull request from it.
- For Dependabot, a maintainer reviews the update and pushes a commit to its branch. An empty one is
  enough.

### Leftover scratch environments

The key of an environment is `javasdk-ci-<run>-<attempt>-<leg>`. Once a day,
`scratch-env-sweep.yml` looks for those older than 6 hours and posts them to Slack. The job summary
names them.

- **Found, none deleted:** the sweep only lists until an administrator turns deletes on. The delete
  step of the run in the key says why the environment stayed.
- **Not all deleted:** the summary says what the API answered. Run the workflow again, or delete the
  environments by hand.
- **Did not complete:** the result is unknown. Read the log and run the workflow again.

### Settings in GitHub

The live tests need these settings, which are in place:

- Two organization secrets are shared with this repository. Do not set them in the repository itself,
  where they would replace those of the organization.
  - `PERMITIO_SDK_CI_PROJECT_API_KEY`, a project-level API key of the CI project. It can create,
    read and delete environments and read their API keys.
  - `PERMITIO_RND_SLACK_WEBHOOK_URL`, for the results of releases, of the sweep and of the
    [weekly comparison of the API specs](api-specs/README.md#see-what-changed), and for a failed
    `CI` on `master`.
- Merges into `master` require the check `CI`, and no other job of the workflow.
- The workflow runs of all outside contributors require approval.

The weekly security scan posts with `PERMITIO_SECURITY_ALERTS_SLACK_WEBHOOK_URL`, which is also
shared.

The sweep does not delete anything yet. Other repositories use the same CI project, so an administrator
turns deletes on only after the summary of a sweep names no environment of another repository:

```sh
gh variable set SCRATCH_ENV_SWEEP --body delete -R permitio/permit-java
```

To turn them off, run `gh variable delete SCRATCH_ENV_SWEEP -R permitio/permit-java`.

The settings for releases and for the API reference are in
[PUBLISHING.md](PUBLISHING.md#maintainer-setup).

## Update the models

The classes of `io.permit.client.model` come from the pinned spec. Do not edit a file that starts
with `// Generated by`. Follow [Generate the models](api-specs/README.md#generate-the-models).

## Review dependency updates

The versions of the dependencies are in `gradle/libs.versions.toml`.

The JAR has its own copy of the Gson classes that the SDK uses, in the package
`io.permit.client.internal.gson`. Frameworks such as Spring Boot replace the version of Gson that a
library asks for, and the SDK needs a recent one. The build makes the copy from the sources that Gson
publishes, and `build.gradle` lists the classes. The configuration `bundled` in `gradle.lockfile`
names the version, for the audit and the SBOM.

Gradle uses strict dependency locking and verifies artifact checksums. Review the changed
coordinates in the three `gradle.lockfile` files, and the checksums in
`gradle/verification-metadata.xml`. Verify each new checksum against a trusted source before
committing it. Keep the wrapper JAR and distribution checksum in sync when updating Gradle.

Run OSV-Scanner v2 against all Gradle lockfiles to check for known vulnerabilities.

```sh
osv-scanner scan source --lockfile gradle.lockfile --lockfile api-specs/gradle.lockfile \
  --lockfile strict-nullness/gradle.lockfile --all-packages --format json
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
the Dependabot queue.

The workflows post to Slack with the shared action `slack-notify` of
[permitio/actions](https://github.com/permitio/actions). The `config` of the step says what the
message reports. With `dry-run: true` the action posts nothing and has the message in its output
`payload`.

## Pull requests

Target `master` and describe the behavior change, compatibility impact and test results.
Within a major version, keep public signatures as they are, apart from those whose Javadoc says
"Early access". These can also change in a minor release. Update the [README](README.md) with
public API changes, and give each breaking change of a new major version an entry in the
[migration guide](MIGRATION.md). Use the [security policy](SECURITY.md) for private reports. See
[Publishing](PUBLISHING.md) for the maintainer workflow. A merge into `master` does not publish
packages.
