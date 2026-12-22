# Publishing the Java SDK

The [release workflow](.github/workflows/publish.yaml) publishes the SDK to
`https://maven.permit.io`, a Cloud Storage bucket behind a CDN, and copies it to GitHub
Packages. It runs when a GitHub release is published. Pull requests and merges run checks
without publishing.

The artifact depends on the major version. The workflow reads it from `settings.gradle`.

| Artifact                    | Versions | Oldest Java |
| --------------------------- | -------- | ----------- |
| `io.permit:permit-sdk-java` | 2.x      | 8           |
| `io.permit:permit-java`     | 3.x      | 17          |

## Inspect the build locally

With JDK 25, run

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
```

Inspect the unsigned artifacts in `build/staging/io/permit/` and the API documentation at
`build/docs/javadoc/index.html`. These tasks need no registry credentials.

## Prepare a release

1. Set the default version in `build.gradle`, such as `2.3.0-local` for 2.3.0.
2. Add notes to the [changelog](CHANGELOG.md) under a heading with the version, such as
   `## 2.3.0`. Release candidates use the heading of the final version.
3. Merge to `master`, or to a `release/*` branch for a maintenance release. Wait for `CI`.
   Create such a branch from a commit of `master`, since `CI` fails if it starts with others.
4. Run a [rehearsal](#rehearse-a-release).
5. Publish a GitHub release. Name the tag after the version with no leading `v`, such as
   `2.3.0` or `3.0.0-rc.1`. Mark a release candidate as a prerelease. For a maintenance
   release, clear **Set as the latest release** if a newer major version exists.

## What the workflow does

| Job               | Purpose                                                                    |
| ----------------- | -------------------------------------------------------------------------- |
| `validate`        | Checks the tag, version, branch, changelog, `CI` and both environments     |
| `build`           | Builds and tests once, and records the hash of every file                  |
| First approval    | Allows the use of the signing key and the upload account                   |
| `stage`           | Signs the files, uploads them to `staging/<version>/` and reads them back  |
| `test-staged`     | Uses the copy that was read back from new Gradle and Maven projects        |
| `check-approval`  | Checks again that publishing still needs an approval                       |
| Second approval   | Allows publishing, which cannot be undone                                  |
| `publish`         | Attests the files, copies them to the public path, then updates the list   |
| `verify`          | Downloads from `https://maven.permit.io` and repeats the consumer projects |
| `github-packages` | Copies the files to GitHub Packages                                        |
| `notify`          | Posts the outcome to Slack                                                 |

The staged files are not public. `test-staged` has no credentials, so the code that Gradle and
Maven download never runs next to the signing key or the cloud token. `publish` compares each
staged file with the bytes that were tested and copies that exact object generation.

`maven-metadata.xml` lists the published versions and is written last. The new version is
merged into the existing list. A release candidate can be `latest` but never `release`. Gradle's
`latest.release` and `2.+` and Maven's version ranges ignore that and can select a release
candidate, so tell users to pin an exact version.

`github-packages` starts after the second approval, even if `publish` then fails. Its own
failure appears in the Slack message but does not stop the release.

### The two approvals

`stage` uses the `release` environment and `publish` uses `release-publish`. GitHub creates a
missing environment without protection when a job names it. The workflow therefore reads both
environments through the GitHub API first, in jobs that have no credentials. `stage` and
`publish` check again before they do anything else, since a rerun of one job skips the jobs
before it. The workflow stops if an environment is missing, has no required reviewers, allows
self-review or administrator bypass, or accepts every branch and tag.

Both environments use the same upload account. The second approval is a stop for people to
check the staged release. It does not limit what the account could do in the first job.

## Rehearse a release

Start the workflow by hand from `master` or a `release/*` branch.

```sh
gh workflow run publish.yaml --ref master
```

A manual run is always a rehearsal. It uses a version of its own, such as
`2.3.0-rehearsal.<run ID>`, so its files never conflict with the real release. It needs the
first approval, then signs, stages and tests that version and stops. The second approval,
attestations, public files, GitHub Packages and Slack are not part of it. The `publish` script
also refuses a rehearsal version. A rehearsal does not wait for a release or hold one up.

Rehearse after every change of the signing key. Do not change the key between two attempts of
one release: the new key cannot verify the signatures that the first attempt staged.

## Rerun a failed release

Use **Re-run failed jobs** on the same run. Jobs that need approval ask for it again. GitHub
allows reruns for 30 days after the run started, and the saved build expires then too. Finish
both approvals and any rerun within that time. After it, release a new version.

Releases run one at a time. A release that waits for an approval holds up the next one, so
reject the approval of a release you will not finish.

- A file that already exists with the same bytes is skipped. The workflow compares first,
  because Cloud Storage answers 403 to any upload over an existing file.
- A published file with different bytes fails the run. Release a new version.
- Staged files are in a folder named after the hash of the build. Another build of the same
  version gets another folder, since staged files cannot be replaced.
- Signatures from an earlier attempt are reused, since signing again changes their bytes.
- Every write names the object generation it expects. If two runs overlap, one of them
  retries or fails, and neither overwrites a published file.

Prefer rerunning the failed jobs to rerunning all jobs, which builds again. The build is
reproducible, so it produces the same bytes when the commit and the build tools are the same.
GitHub Packages accepts each version once. If it holds only part of a version, an administrator
must delete that version there before the job can pass.

Published files cannot be replaced, and caches keep them for a day. To withdraw a bad version,
publish a fixed one and mark the bad one in its release notes and in the changelog.

## Maintainer setup

An administrator does these steps by hand, in this order.

1. Delete the Maven Central credentials from the repository secrets and revoke them. Releases no
   longer use them.
2. Protect `release/*` with the same rules as `master`, since releases come from both. Also
   restrict who can create such a branch, since a new branch can hold commits nobody reviewed.
3. Create the `release-publish` environment. Add required reviewers, turn off self-review and
   administrator bypass, and allow deployments from version tags only (`[0-9]*`).
4. Give `release` the same protection. Also allow `master` and `release/*`, for rehearsals.
5. Add the variables and secrets below.
6. Add `release-publish` to the environments that the Terraform of the Maven repository
   accepts. Do this last, so that an unprotected environment never has cloud access.

| Name                                   | Type     | Environments                 |
| -------------------------------------- | -------- | ---------------------------- |
| `MAVEN_REPO_BUCKET`                    | Variable | `release`, `release-publish` |
| `GCP_MAVEN_WORKLOAD_IDENTITY_PROVIDER` | Variable | `release`, `release-publish` |
| `GCP_MAVEN_UPLOAD_SA`                  | Variable | `release`, `release-publish` |
| `GPG_SIGNING_KEY`                      | Secret   | `release`                    |
| `GPG_SIGNING_PASSPHRASE`               | Secret   | `release`                    |

Keep the signing secrets in the environment only, not in the repository, so that a job cannot
read them without approval. Confirm that consumers can retrieve the public signing key.
The repository must allow the `google-github-actions/auth` action.

GitHub exchanges its identity token for a Google Cloud token that expires after 30 minutes, so
no cloud key is stored. The upload account needs to

- read and list objects in the bucket, to compare files and to copy them from staging
- create objects under `io/permit/` and `staging/`
- replace only `maven-metadata.xml` and its checksum and signature files

The load balancer serves `io/permit/` only. It caches the files of a version for a day and
never caches `maven-metadata.xml` or its checksum and signature files. Any other path is a 404.
The workflow stores matching `Cache-Control` headers, but the load balancer decides.

GitHub Packages uses the short-lived `GITHUB_TOKEN` of its job.
