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

The maintainers confirm the impact privately and work on a fix or mitigation. They coordinate
a disclosure date with you once a remedy is available. Please keep the details private until
that date.

## Protecting the client

Keep Permit API keys on the server and use a separate environment for testing. Configure
trusted PDP and API endpoints. Use HTTPS for remote services. Derive user keys from
authenticated application state, validate the requested tenant and resource, and keep
access denied when a permission check cannot complete.

[report]: https://github.com/permitio/permit-java/security/advisories/new
