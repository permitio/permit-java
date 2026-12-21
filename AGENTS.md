# Working on the Permit.io Java SDK

Use JDK 25 and the Gradle wrapper. The library and example classes target Java 8 bytecode.
The package coordinates are `io.permit:permit-sdk-java`.

## Checks

Follow [Contributing](CONTRIBUTING.md) to install workflow tools. From the repository root, run

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
pnpm test
pnpm exec prek run --all-files
```

- Format handwritten Java with `./gradlew format`. Run `./gradlew formatCheck` to verify it.
- Test single behaviors with `./gradlew test --tests 'fully.qualified.TestName'`. Use
  synthetic inputs and local HTTP fixtures. Keep credentials, request headers and raw
  responses out of source and logs.
- `integrationTest` uses live services. The `syncUser` example writes to Permit. Require
  explicit approval and a disposable environment for these operations.
- Preserve public signatures and keep Javadoc and runnable examples aligned with changes.
  Review OpenAPI generation separately from handwritten client logic.
- Include dependency locks and verification metadata with dependency updates. Verify the
  origin and checksums of new artifacts before accepting them.
- Keep workflow scripts in `.github/scripts` and their private pnpm project at the root.
  Use local previews for notification changes.
  For consumer upgrades, see [MIGRATION.md](MIGRATION.md).
