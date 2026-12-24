# Java SDK changelog

This history covers stable numbered versions. Version 2.3.0 and later are on
`https://maven.permit.io`. Earlier versions are on [Maven Central][central]. See
[GitHub tags][tags] for prereleases and intermediate builds, and the
[migration guide](MIGRATION.md) for breaking changes.

## 2.3.0

**Not released yet.** The current version is 2.2.5 on Maven Central.

- The SDK moved to `https://maven.permit.io` and is no longer published to Maven Central.
  Add the repository as shown in the [install instructions](README.md#install). The
  coordinates `io.permit:permit-sdk-java` stay the same.
- `resourceRelations.list` reads the paginated reply of the API.
- `resourceRoles.updateRoleDerivationConditions` sends `PUT`, the method the API defines.
- `Attributes` carries free-form values, so `resourceInstances.update` can send attributes.
- `resourceActionGroups` reads the ids that the API sends, which have no dashes. Before, every
  call that returned an action group failed.
- `AttributeType` has the values `OBJECT` and `OBJECT_ARRAY`. Before, the type of such an
  attribute was null.
- The read timeout of proxied facts calls is ten seconds longer than the facts sync wait.
- Members that 3.0 removes are marked as deprecated. Their Javadoc names a replacement, or
  says that there is none.
- The first `Permit` client of a process logs one warning: 2.x will be deprecated when 3.0.0
  ships. Version 3.0.0 is a new artifact, `io.permit:permit-java`, with the package
  `io.permit.client`.
- The clients do not follow HTTP redirects. Configure the final PDP and API addresses.
- Debug logs no longer contain request URLs, response bodies or the configuration.
- The SDK uses OkHttp 4.12, as 2.2.5 did. It also runs with the OkHttp 4.9 and 4.10 that Spring
  Boot 2.7 and 3.0 manage.
- The SDK depends only on OkHttp, Gson and SLF4J 1.7, and also runs with SLF4J 2. It no longer
  brings Logback, so an application that has no SLF4J provider of its own must add one to see
  logs.
- A Maven application that declares the SDK before Logback 1.3 or later, or another SLF4J 2
  provider, must declare `org.slf4j:slf4j-api` 2.x itself to see logs.
- An application that uses a library that only the SDK brought, such as Guava, Jackson or
  `jakarta.annotation-api`, must declare it.
- The SDK brings Gson 2.15 instead of 2.9. Nested attributes that are written as an anonymous
  class, such as `new HashMap() {{ put("level", 3); }}`, are now sent. Gson 2.9 left them out,
  so a policy that reads them can now decide differently.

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
