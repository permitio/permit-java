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

The current stable 2.x line and `master` are the targets for security fixes. If possible,
confirm the affected behavior on the latest stable version. Mention older affected versions
in your report.

The maintainers answer a report within 7 days. They confirm the impact privately, and release a fix
or publish an advisory within 90 days of the report. They coordinate the disclosure date with you.
Please keep the details private until that date.

## Protecting the client

Keep Permit API keys on the server and use a separate environment for testing. Configure
trusted PDP and API endpoints. Use HTTPS for remote services. Derive user keys from
authenticated application state, validate the requested tenant and resource, and keep
access denied when a permission check cannot complete.

## Checking signatures

The files of version 2.3.0 and later are signed with the key at
<https://maven.permit.io/permit-release-key.asc>. Its fingerprint is
`505830B38B1583642E84E1BC188D05DA3F458CA6`.

[report]: https://github.com/permitio/permit-java/security/advisories/new
