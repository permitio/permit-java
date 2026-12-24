# Working on the Permit.io Java SDK

Use JDK 25 and the Gradle wrapper. The library targets Java 17 bytecode. The package coordinates
are `io.permit:permit-java`, and all code is in `io.permit.client`.

## Checks

Follow [Contributing](CONTRIBUTING.md) to install workflow tools. From the repository root, run

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
pnpm test
pnpm exec prek run --all-files
```

- Format handwritten Java with `./gradlew format`. Run `./gradlew formatCheck` to verify it.
- Test single behaviors with `./gradlew :test --tests 'fully.qualified.TestName'`. Use
  synthetic inputs and local HTTP fixtures. Keep credentials, request headers and raw
  responses out of source and logs.
- `liveTest` writes to Permit. Require explicit approval and a disposable environment for it, and
  for anything else that writes to a live service.
- A new public method that sends a request needs a live scenario, or a line in `local-only.txt`. See
  [Live tests](CONTRIBUTING.md#live-tests).
- `compileJava` runs Error Prone, NullAway and strict doclint. Give each new package a
  `package-info.java` with `@NullMarked`.
- Read and write JSON with the copy of Gson in `io.permit.client.internal.gson`, which the build
  makes. Do not make Gson a dependency, because Spring Boot would replace its version.
- `module-info.java` exports the public packages. Add a new public package there.
  `PublishedJarTest` uses the JAR from the class path and from the module path.
- Put implementation classes in `io.permit.client.internal`. The API snapshot leaves it out, and a
  test fails if a public signature names one of its types. `Endpoint` is the only class that builds
  a URL or adds the API key. `Failures` creates every exception for a failed call.
- A failed call always throws. Never turn a failure or an unclear reply into a decision. See
  [Decisions](docs/decisions.md).
- Only `internal.json.JsonInput` reads the JSON of a successful reply, and only `JsonOutput` writes
  JSON. `ErrorBody` reads that of an error reply, and never fails.
- Follow [Add an API operation](docs/adding-operations.md) to add a method for an operation.
- `strict-nullness` is an application that uses the SDK and checks nullness strictly. `check`
  compiles it.
- `check` compares the public API with `api/permit-java.txt`. After an intended change, run
  `./gradlew updateApiSnapshot` and commit the file.
- Preserve public signatures within a major version, apart from those whose Javadoc says "Early
  access", which can also change in a minor release. Keep Javadoc aligned with changes. Review
  generated models separately from handwritten client logic.
- `ReadmeTest` holds the Java code of the README, and `MigrationGuideTest` that of the migration
  guide. Change the text and the test together.
- Pinned API specs and the operation registry are in `api-specs`. Read its
  [README](api-specs/README.md) before you change a spec, or add or drop an operation.
- The models in `io.permit.client.model` are generated from the pinned spec. Change
  `api-specs/specs/models.json` or the generator, then run `./gradlew :api-specs:generateModels`.
  `check` fails when a committed model differs. Update the API snapshot with them.
- Include dependency locks and verification metadata with dependency updates. Verify the
  origin and checksums of new artifacts before accepting them.
- Keep workflow scripts in `.github/scripts` and their private pnpm project at the root.
  Use local previews for notification changes.
- To move an application from 2.x, follow [MIGRATION.md](MIGRATION.md).
