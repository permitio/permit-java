# Publishing the Java SDK

The [release workflow](.github/workflows/publish.yaml) publishes the SDK to
`https://maven.permit.io` and copies it to GitHub Packages. GitHub Pages serves that address from the
repository [permitio/maven](https://github.com/permitio/maven). The workflow runs when a GitHub
release is published. Pull requests and merges run checks without publishing.

The artifact is `io.permit:permit-java`, which needs Java 17. The workflow reads its name from
`settings.gradle`. The artifact of 2.x, `io.permit:permit-sdk-java`, is deprecated and gets no more
releases.

## Inspect the build locally

With JDK 25, run

```sh
./gradlew --no-daemon --warning-mode fail clean check javadoc stage
```

Inspect the unsigned artifacts in `build/staging/io/permit/` and the API documentation at
`build/docs/javadoc/index.html`. These tasks need no registry credentials.

## Prepare a release

1. Set the default version in `build.gradle`, such as `3.1.0-local` for 3.1.0. For a final version,
   also set it in the install instructions of the [README](README.md) and in the command of the
   [security policy](SECURITY.md#verifying-a-release).
2. Add notes to the [changelog](CHANGELOG.md) under a heading with the version, such as
   `## 3.1.0`. Release candidates use the heading of the final version.
3. Merge to `master`, or to a `release/*` branch for a maintenance release. Wait for `CI`.
   Create such a branch from a commit of `master`, since `CI` fails if it starts with others.
4. Run a [rehearsal](#rehearse-a-release).
5. Publish a GitHub release. Name the tag after the version with no leading `v`, such as
   `3.1.0` or `3.1.0-rc.1`. Mark a release candidate as a prerelease. For a maintenance
   release, clear **Set as the latest release** if a newer version exists.
   Never publish it before its commit is on `master`, or on the `release/*` branch, and `CI` is
   green there: the workflow refuses such a release, and its version number may then be used up.

## What the workflow does

| Job               | Purpose                                                                     |
| ----------------- | --------------------------------------------------------------------------- |
| `validate`        | Checks the tag, version, branch, changelog, `CI` and both environments      |
| `build`           | Builds and tests once, and records the hash of every file                   |
| First approval    | Allows the use of the signing key                                           |
| `sign`            | Signs the files and records the hash of every signed file                   |
| `test-signed`     | Uses the signed files from new Gradle and Maven projects                    |
| `check-approval`  | Checks again that publishing still needs an approval                        |
| Second approval   | Allows publishing, which cannot be undone                                   |
| `publish`         | Attests the files and merges them into `permitio/maven` with a pull request |
| `verify`          | Downloads from `https://maven.permit.io` and repeats the consumer projects  |
| `github-packages` | Copies the files to GitHub Packages                                         |
| `reference`       | Deploys the Javadoc of a final version to GitHub Pages                      |
| `notify`          | Posts the outcome to Slack                                                  |

`test-signed` has no credentials, so the code that Gradle and Maven download never runs next to the
signing key or the token for `permitio/maven`. `publish` uses only files with the recorded hashes.

One commit adds all files of a version and lists it in `maven-metadata.xml`, so a version is
published completely or not at all. The [check][maven-check] of `permitio/maven` verifies the
attestation of each file and signature, and refuses a change to a published file. Its workflow then
approves the pull request, and `publish` merges it. A release candidate can be `latest` in the list
but never `release`. Gradle's `latest.release` and `3.+` and Maven's version ranges ignore that and
can select a release candidate, so tell users to pin an exact version.

The deployment to GitHub Pages takes a few minutes, and caches can keep the old list for 10 more.
`verify` waits up to 25 minutes.

`github-packages` starts after the second approval, even if `publish` then fails. Its own
failure appears in the Slack message but does not stop the release.

### The API reference

`https://permitio.github.io/permit-java/` shows the Javadoc of the newest final version. The
[reference workflow](.github/workflows/reference.yml) takes the `-javadoc.jar` from
`https://maven.permit.io`, verifies its attestation and deploys its pages. A release candidate does
not change the site, so its Slack message says that this job did not run. A maintenance release of
an older line keeps the newest version there. A failure appears in the Slack message and does not
stop the release. Then rerun the failed jobs, or start the deployment by hand:

```sh
gh workflow run reference.yml --ref master
```

Pull requests build the Javadoc without deploying it, and fail on a warning.

### The two approvals

`sign` uses the `release` environment and `publish` uses `release-publish`. GitHub creates a
missing environment without protection when a job names it. The workflow therefore reads both
environments through the GitHub API first, in jobs that have no credentials. `sign` and
`publish` check again before they do anything else, since a rerun of one job skips the jobs
before it. The workflow stops if an environment is missing, has no required reviewers, allows
administrator bypass, or accepts every branch and tag.

Whoever starts a release may also approve it, since the team is small.

Only the second environment has the key of the app that can write to `permitio/maven`.

## Rehearse a release

Start the workflow by hand from `master` or a `release/*` branch.

```sh
gh workflow run publish.yaml --ref master
```

A manual run is always a rehearsal. It uses a version of its own, such as
`3.1.0-rehearsal.<run ID>`, so its files never conflict with the real release. It needs the
first approval, then signs and tests that version and stops. The second approval, attestations,
`permitio/maven`, GitHub Packages and Slack are not part of it. The script that publishes also
refuses a rehearsal version. A rehearsal does not wait for a release or hold one up.

Rehearse after every change of the signing key. To try the second half too, publish a release
candidate.

## Rerun a failed release

Use **Re-run failed jobs** on the same run. Jobs that need approval ask for it again. GitHub
allows reruns for 30 days after the run started, and the saved build expires then too. Finish
both approvals and any rerun within that time. After it, release a new version.

Releases run one at a time. A release that waits for an approval holds up the next one, so
reject the approval of a release you will not finish.

- A version that `permitio/maven` already has with the same bytes is skipped. With different bytes,
  the run fails. Release a new version.
- A rerun of `publish` replaces the commit in the open pull request of the first attempt.
- If another version was published in the meantime, `publish` fails. A rerun starts from the new list.
- If `verify` finds nothing, look at the [deployments][maven-runs] of `permitio/maven` first. If the
  last one failed, start a new one with `gh workflow run publish.yml --repo permitio/maven --ref main`.
  Then rerun `verify` here.

Prefer rerunning the failed jobs to rerunning all jobs, which builds again. The build is
reproducible, so it produces the same bytes when the commit and the build tools are the same.
GitHub Packages accepts each version once. If it holds only part of a version, an administrator
must delete that version there before the job can pass.

Never replace or delete a published file, since build tools and proxies keep their copies. To
withdraw a bad version, publish a fixed one and mark the bad one in its release notes and in the
changelog.

## Maintainer setup

An administrator does these steps by hand, in this order.

1. Delete the Maven Central credentials from the repository secrets and revoke them. Releases no
   longer use them.
2. Protect `release/*` with the same rules as `master`, since releases come from both. Also
   restrict who can create such a branch, since a new branch can hold commits nobody reviewed.
3. Create the `release-publish` environment. Add required reviewers, turn off administrator
   bypass, and allow deployments from version tags only (`[0-9]*`).
4. Give `release` the same protection. Also allow `master` and `release/*`, for rehearsals.
5. Create a private GitHub App for the organization with write access to contents and pull requests
   and read access to checks and commit statuses. Install it on `permitio/maven` only. Do not give it
   access to workflows, since a workflow there could approve anything. Add it to the bypass list of
   the rule there that restricts who creates branches, and of no other rule.
6. Check that `permitio/maven` has the settings in its [README][maven], and that only administrators
   can create version tags here. The attestations are only as good as these tags.
7. For the API reference, open **Settings**, **Pages** and choose **GitHub Actions** as the source.
   In the `github-pages` environment, allow deployments from `master` and from version tags
   (`[0-9]*`) only.
8. Add the variable and the secrets below. Do this last, so that an unprotected environment never
   has them.

| Name                     | Type     | Environment       | Value                             |
| ------------------------ | -------- | ----------------- | --------------------------------- |
| `GPG_SIGNING_KEY`        | Secret   | `release`         | The private signing key, armored  |
| `GPG_SIGNING_PASSPHRASE` | Secret   | `release`         | The passphrase of the signing key |
| `MAVEN_APP_CLIENT_ID`    | Variable | `release-publish` | The client ID of the app          |
| `MAVEN_APP_PRIVATE_KEY`  | Secret   | `release-publish` | A private key of the app          |

Keep the secrets in the environments only, not in the repository, so that a job cannot read them
without approval. Confirm that consumers can retrieve the public signing key from
`https://maven.permit.io/permit-release-key.asc`.

`sign` stops if the key does not have the fingerprint in `GPG_SIGNING_FINGERPRINT` in the
[release workflow](.github/workflows/publish.yaml). When you replace the key, change the fingerprint
there and in the [security policy](SECURITY.md), and publish the new public key. Releases use the
workflow of their tag, so merge this change before you tag a version.

The token of the app is valid for an hour at most, and only for `permitio/maven`. The
[README][maven] there describes its settings and the limits of GitHub Pages. The address
`maven.permit.io` belongs to Permit, so the files can move to another host without a change for users.

GitHub Packages uses the short-lived `GITHUB_TOKEN` of its job.

[maven]: https://github.com/permitio/maven#readme
[maven-check]: https://github.com/permitio/maven/blob/main/.github/scripts/check.ts
[maven-runs]: https://github.com/permitio/maven/actions/workflows/publish.yml
