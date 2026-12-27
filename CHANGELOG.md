# Java SDK changelog

This history covers stable numbered versions. Version 2.3.0 and later are on
`https://maven.permit.io`. Earlier versions are on [Maven Central][central]. See
[GitHub tags][tags] for prereleases and intermediate builds, and the
[migration guide](MIGRATION.md) for breaking changes.

## 3.1.0

### Stricter checks

These calls now throw an `IllegalArgumentException` before anything is sent. In 3.0.0 the API gets
the request.

- A list refuses a blank text in every filter: `search`, `searchOperator`, `status`, `type`, all
  filters of `ApiKeyListOptions`, `AuditLogListOptions` and `ConditionSetRuleListOptions`, and each
  text in a list. The `search` of `UserListOptions`, the `role` of `UserListOptions` and
  `TenantUserListOptions`, and the value of an attribute filter can still be blank. In 3.0.0 a list
  of tenants, users of a tenant, roles, resources, groups, condition sets or user invites with an
  empty `search` returns the full list. To get the full list, leave the filter out.
- `RoleAssignmentCreate`, `RoleAssignmentRemove`, `UserRoleCreate` and `UserRoleRemove` refuse a
  blank tenant and a blank resource instance. `GroupAddRole` refuses a blank resource instance. Its
  tenant, which the API does not use, can still be blank.
- `UserInviteCreate` and `UserInviteUpdate` refuse a blank tenant ID and a blank resource instance
  ID.
- `apiKeys().get("scope")` is refused, because it reads the scope of the client's own key. Use
  `getScope()`.
- `resourceInstances().get("detailed")` is refused, because it reads the detailed list. Name an
  instance with this key by its resource too, such as `document:detailed`.
- `conditionSets().create` refuses a `resourceId` if the type is `USERSET` or is not set. 3.0.0
  accepts the call, and the API ignores the resource.
- `ProxyConfigSecret` refuses a blank token, a blank user name with a blank password, no headers and
  a blank header value. `proxyConfigs().create` and `update` refuse such a secret that was read from
  a proxy config. A user name or a password alone is sent.

### Changes

- When the API refuses `userInvites().approve` with status 400, the message of the exception leaves
  out what the API says, because it can hold an email address. `detail()` has it.
- `AuditLogListOptions` has `from` and `to`, for a time range with only a start or only an end.
- The Javadoc says which permissions and rules of the target a copy of an environment deletes, and
  that removing a role can throw `NotFoundException` if an earlier attempt of the call removed it.

### Fixes

- A client no longer keeps a scope that it cannot use, such as one with an environment and no
  project. The call that gets such a reply throws `UnexpectedResponseException`, and the next call
  asks again. In 3.0.0 every later call of that client fails.

## 3.0.0

- The SDK requires Java 17 and moves to the `io.permit:permit-java` artifact and the
  `io.permit.client` package. The [migration guide](MIGRATION.md#from-2x-to-30) gives each change it
  describes an ID, and starts with those that the compiler does not find.
- The JAR is the Java module `io.permit.client`, and also works on the class path. Its only
  dependency is the JSpecify annotations, and no longer OkHttp, Kotlin, SLF4J or Gson. It has a
  private copy of the Gson classes that it uses, so it works next to any version of Gson.
- Requests of `io.permit.client` use the JDK's HTTP client, with one time limit for each call and
  retries only where sending twice is safe. See [the HTTP client](docs/http-client.md).
- `Permit.builder()` creates a client that cannot change. `withScope` and `withTimeout` return other
  clients on the same connections, in place of the context that 2.x changes for every caller. A list
  comes as one `Page`, or as a `Paged` that reads pages as a loop needs them. `list()` and `all()`
  need no options.
- Lists of tenants, roles, resources, actions and action groups can be filtered by attributes, with
  `attributeEquals(name, value)` of their options.
- `factsViaPdp` sends facts through the PDP container. `waitForSync` asks it to wait until a change
  reaches it, only for the writes that can wait, and gives the call that much more time. The PDP acts
  on the environment of its own API key, so facts calls on a client from `withScope` then throw.
- `Permit` has the decisions: `check`, `bulkCheck`, `filterObjects`, `checkInAllTenants`, `checkUrl`,
  `getUserPermissions` and `getUserTenants`. Every one sends the context of the client, which 2.x
  sends only with `check` and `checkInAllTenants`, so a policy that reads it can decide differently.
  A reply that is not a decision throws. See [Decisions](docs/decisions.md).
- `noDefaultTenant()` on the builder refuses a decision about a resource without a tenant, in place of
  using the default tenant.
- `Permit.getAuthorizedUsers` returns the users who may do an action on a resource.
  `getLocalRoleAssignments` and `getAllLocalRoleAssignments` list the role assignments that the PDP
  container holds, and need no options. `authZen()` has the AuthZEN evaluations, searches and metadata
  of the PDP. `AuthZenResource.inTenant` names the tenant, for which AuthZEN has no field.
- `PermitApiException.additionalInfo()` has the details that the API adds to some errors, such as
  the reports of a condition set that it refuses. The message of the exception has only a short form
  of these reports.
- `environments().startCopy` copies an environment in a task, and can wait up to 60 seconds for its
  end. `getCopyResult` reads the result.
- Version 2.x, `io.permit:permit-sdk-java`, is deprecated and gets no more fixes.

## 2.3.0

This version fixes [GHSA-97mx-qfph-6hvv][advisory], severity High. All earlier versions are
affected.

### Stricter checks

These checks can break code that worked with 2.2.5.

- API methods encode each key in the URL path as one segment. Pass keys as they are. A key that
  your code already percent-encodes, such as `a%2Fb`, is encoded again.
- API methods throw an `IllegalArgumentException` if such a key is empty, contains `/`, or has a
  `.` or `..` segment. They refuse a null key too.
- When facts are proxied through the PDP, the key of a user, tenant or resource instance also must
  not contain a backslash, `?`, `#`, percent-encoding or a control character, or end with `;`.
- Permission checks accept only a JSON boolean as a decision. They throw an `IOException` if a
  successful reply has no such decision, repeats a name or is not strict JSON.
- `checkInAllTenants` returns only the tenants that the reply allows. It throws an `IOException`
  if an entry has no decision.
- `getUserPermissions` and `getUserTenants` throw an `IOException` if the reply has a null entry.
- A `Resource` with a blank type or key throws an `IllegalArgumentException`. This includes
  `withKey("")` and `Resource.fromString("document:")`. To check the resource type, omit the key,
  as in `document`, or pass `null`.
- A call whose PDP, OPA or API address is unset, has a fragment, or is not an HTTP URL with a
  host, throws an `IllegalArgumentException`.

### Other changes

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
- Many members that 3.0 removes are marked as deprecated. Their Javadoc names a replacement, or
  says that there is none. Others are not marked, such as `getToken` and `getPdpAddress` of
  `PermitConfig`. See the [migration guide](MIGRATION.md#from-2x-to-30).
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

[advisory]: https://github.com/permitio/permit-java/security/advisories/GHSA-97mx-qfph-6hvv
[central]: https://central.sonatype.com/artifact/io.permit/permit-sdk-java
[tags]: https://github.com/permitio/permit-java/tags
