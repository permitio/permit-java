# Security policy

## Reporting a vulnerability

[Report a vulnerability privately][report] in the **Security** tab. If the form is
unavailable, contact <support@permit.io>. Keep reports out of public issues and pull requests.

Include your SDK version or commit, JDK version, affected methods, expected behavior and
steps to reproduce. Use synthetic user and resource data. Redact authorization headers,
API keys, customer details and raw responses from any logs you share.

If a credential was exposed, contact its owner to arrange rotation immediately. Retain the
commit, path and line for investigation. Do not include the credential in the report.

## Supported versions and disclosure

| Version       | Artifact                    | Security fixes                        |
| ------------- | --------------------------- | ------------------------------------- |
| 3.x           | `io.permit:permit-java`     | Yes, in a new version                 |
| 2.x and older | `io.permit:permit-sdk-java` | No. It is deprecated, so move to 3.x. |

The [migration guide](MIGRATION.md) describes the move from 2.x. If possible, confirm the affected
behavior on the latest version. Mention older affected versions in your report.

The maintainers answer a report within 7 days. They confirm the impact privately, and release a fix
or publish an advisory within 90 days of the report. They coordinate the disclosure date with you.
Please keep the details private until that date.

## Protecting the client

Keep Permit API keys on the server and use a separate environment for testing. Configure
trusted PDP and API endpoints. Use HTTPS for remote services. Derive user keys from
authenticated application state, and validate the requested tenant and resource.

Every call that fails throws an unchecked exception. Keep access denied when a check throws, as
[Failures](README.md#failures) shows. The cloud PDP does not evaluate attribute-based rules, and its
reply does not say so. Use the PDP container if your policy has such rules.

## Verifying a release

The release workflow attests each JAR, POM and module file. With the GitHub CLI, check that a file
came from it:

```sh
gh attestation verify permit-java-3.0.0.jar --repo permitio/permit-java \
  --signer-workflow permitio/permit-java/.github/workflows/publish.yaml
```

The command fails if the workflow did not attest exactly this file.

The workflow also attests a list of the runtime dependencies for each JAR, with their versions. This
SBOM has the CycloneDX format and is only in the attestation, not in the Maven repository. Verify and
print it:

```sh
gh attestation verify permit-java-3.0.0.jar --repo permitio/permit-java \
  --signer-workflow permitio/permit-java/.github/workflows/publish.yaml \
  --predicate-type https://cyclonedx.org/bom \
  --format json --jq '.[0].verificationResult.statement.predicate'
```

It has the versions that the SDK was built with. Your build can choose others.

## Checking signatures

The files of version 2.3.0 and later are signed with the key at
<https://maven.permit.io/permit-release-key.asc>. Its fingerprint is
`505830B38B1583642E84E1BC188D05DA3F458CA6`.

[report]: https://github.com/permitio/permit-java/security/advisories/new
