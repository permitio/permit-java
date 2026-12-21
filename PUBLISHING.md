# Publishing the Java SDK

The [publishing workflow](.github/workflows/publish.yaml) distributes
`io.permit:permit-sdk-java` to Maven Central and GitHub Packages. It runs when a GitHub
release is published. Pull requests and pushes to `master` run checks without publishing.

## Inspect the build locally

With JDK 25, run

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
```

Inspect the unsigned artifacts in `build/staging/io/permit/permit-sdk-java/` and the API
documentation at `build/docs/javadoc/index.html`. These tasks need no registry credentials.

## Maintainer setup

Keep publishing access restricted to the GitHub Actions `release` environment. GitHub
Packages uses the workflow's short-lived `GITHUB_TOKEN` with package write access.
Maven Central publishing uses the Central Portal user token and the project's signing key.

| GitHub Actions secret    | Purpose                                             |
| ------------------------ | --------------------------------------------------- |
| `MAVEN_CENTRAL_USERNAME` | Username component of the Central Portal user token |
| `MAVEN_CENTRAL_PASSWORD` | Password component of the same token                |
| `GPG_SIGNING_KEY`        | Private signing key for the Central artifacts       |
| `GPG_SIGNING_PASSPHRASE` | Passphrase that unlocks the signing key             |

The publisher must have access to the `io.permit` namespace. Confirm that consumers can
retrieve the public signing key. Keep private keys and registry credentials in secret
storage. Never put them in source, command arguments or build logs.

## Release checks

The tag must identify a commit already on `master`. Use a numeric version such as
`2.2.5` with no leading `v`. A suffix such as `-rc.1` requires a GitHub prerelease.
Confirm the target version is unused in both registries and the changelog is current.

The workflow verifies the tag, tests, Javadoc and staged artifacts. The publish job checks
their checksums, attests the build and dependency inventory, signs the artifacts, then
publishes to both registries. The verification job compares the published files with
the original build and checks the attestations.

If a step fails after an upload starts, inspect the workflow run, the Central Portal
deployment and GitHub Packages before retrying. Check which files and versions are already
available. A failed verification step can follow a successful upload.

- [Central Portal](https://central.sonatype.com/)
- [Maven Central artifact](https://central.sonatype.com/artifact/io.permit/permit-sdk-java)
- [GitHub Packages](https://github.com/permitio/permit-java/packages)
