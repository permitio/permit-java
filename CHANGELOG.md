# Java SDK changelog

This history covers stable numbered versions. Version 2.3.0 and later are on
`https://maven.permit.io`. Earlier versions are on [Maven Central][central]. See
[GitHub tags][tags] for prereleases and intermediate builds, and the
[migration guide](MIGRATION.md) for breaking changes.

## 2.3.0

- The SDK moved to `https://maven.permit.io` and is no longer published to Maven Central.
  Add the repository as shown in the [install instructions](README.md#install). The
  coordinates `io.permit:permit-sdk-java` stay the same.
- `resourceRelations.list` reads the paginated reply of the API.
- `resourceRoles.updateRoleDerivationConditions` sends `PUT`, the method the API defines.
- `Attributes` carries free-form values, so `resourceInstances.update` can send attributes.
- The read timeout of proxied facts calls is ten seconds longer than the facts sync wait.
- Members that 3.0 removes are marked as deprecated, and their Javadoc names a replacement.
- The first `Permit` client of a process logs one warning: 2.x will be deprecated when 3.0.0
  ships. Version 3.0.0 is a new artifact, `io.permit:permit-java`, with the package
  `io.permit.client`.

## 2.2

- **2.2.5** updated Javadoc and moved publishing to the Central Portal.
- **2.2.1** added a timeout policy for facts proxied through the PDP.
- **2.2.0** added support for proxying facts through the PDP.

## 2.1

- **2.1.2** and **2.1.1** share the same tagged SDK source. They support fetching a
  user's permissions directly from OPA.
- **2.1.0** handles HTTP 201 responses when creating a user.

## 2.0

- **2.0.0** added user tenant lookup and exposes `PermitApiError` on permission checks.

## 1.x

- **1.4.0** added bulk checks, checks across tenants and user permission queries.
- **1.3.0** expanded the API clients and corrected API and context error handling.
- **1.2.0** updated the Java 8 build and generated annotations.
- **1.1.0** extended attributes to accept object values.
- **1.0.0** introduced grouped API clients and generated request and response models.

## 0.x

- **0.0.12** added support for Permit Elements.
- **0.0.11** updated Maven Central publication.
- **0.0.6** established the `permit-sdk-java` artifact name.

[central]: https://central.sonatype.com/artifact/io.permit/permit-sdk-java
[tags]: https://github.com/permitio/permit-java/tags
