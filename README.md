# Permit.io Java SDK

Use the Java SDK to check whether a user can perform an action on a resource. The client
asks your Permit policy decision point (PDP) for each decision. It can also save users, assign
roles and manage the rest of your environment through the Permit API.

[Install](#install) · [Check a permission](#check-a-permission) · [Failures](#failures) ·
[Asynchronous code](#asynchronous-and-reactive-code) · [Users and roles](#users-and-roles) ·
[Examples](#examples) · [Choose a PDP](#choose-a-pdp) · [Settings](#settings) ·
[API reference][reference] · [Changelog](CHANGELOG.md) · [Upgrade from 2.x](MIGRATION.md)

## Install

The artifact is `io.permit:permit-java`. It needs Java 17 or later, and is tested on Java 17, 21 and
25. It is in Permit's own Maven repository, `https://maven.permit.io`, and not on Maven Central. The
dependencies of the SDK come from Maven Central, so keep both repositories.

Version 2.x, `io.permit:permit-sdk-java`, is deprecated and gets no more fixes. To move from it,
follow the [migration guide](MIGRATION.md). A coding agent can apply the guide with the
[migration skill](.agents/skills/permit-java-migrate/SKILL.md).

### Maven

Add the repository and the dependency to `pom.xml`:

```xml
<repositories>
  <!-- Maven asks in this order, so keep Maven Central first. -->
  <repository>
    <id>central</id>
    <url>https://repo.maven.apache.org/maven2</url>
    <snapshots>
      <enabled>false</enabled>
    </snapshots>
  </repository>
  <repository>
    <id>permit</id>
    <url>https://maven.permit.io</url>
  </repository>
</repositories>

<dependencies>
  <dependency>
    <groupId>io.permit</groupId>
    <artifactId>permit-java</artifactId>
    <version>3.0.0</version>
  </dependency>
</dependencies>
```

### Gradle

In `build.gradle.kts` with the Kotlin DSL:

```kotlin
repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.permit.io")
        content { includeGroup("io.permit") }
    }
}

dependencies {
    implementation("io.permit:permit-java:3.0.0")
}
```

In `build.gradle` with the Groovy DSL:

```groovy
repositories {
    mavenCentral()
    maven {
        url = uri('https://maven.permit.io')
        content { includeGroup('io.permit') }
    }
}

dependencies {
    implementation 'io.permit:permit-java:3.0.0'
}
```

If `settings.gradle` declares the repositories in `dependencyResolutionManagement`, add the
`maven` block there instead. A company proxy such as Artifactory or Nexus needs
`https://maven.permit.io` as a remote repository.

If your application is a Java module, add `requires io.permit.client;` to its `module-info.java`.

## Check a permission

In the [Permit dashboard][dashboard], create a resource `document` with an action `read`, and a role
that may do it. Create a user with the key `alice`, and give this user the role in the tenant
`default`. Then [run a PDP][pdp] for the environment.

Set `PERMIT_API_KEY` to the API key of the environment. The client looks for the PDP at
`http://localhost:7766`. Set `PERMIT_PDP_URL` if yours is somewhere else.

```java
import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;

public final class DocumentAccess {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            boolean allowed = permit.check(User.of("alice"), "read", Resource.of("document"));
            System.out.println(allowed ? "Allowed" : "Denied");
        }
    }
}
```

It prints `Allowed`. Remove the role from the user, and it prints `Denied` once the PDP has the
change.

In an application, create one client, and close it when the application ends. It holds the
connections, and many threads can use it at the same time. A call blocks its thread until it has the
reply or the timeout is over. See [Asynchronous and reactive code](#asynchronous-and-reactive-code).

Take the key of the user from the session that you authenticated, not from the request.

To test your own code, mock `Permit`, its services and the exceptions with Mockito 5, which can mock
final classes. Or use a real client, and set `pdpUrl` to a local HTTP server that answers
`{"allow": true}`.

### One object, a tenant and attributes

```java
User alice = User.of("alice").withAttribute("department", "engineering");
Resource report = Resource.of("document", "report-7").inTenant("engineering");
boolean allowed = permit.check(alice, "read", report);
```

A resource without `inTenant` is in the `defaultTenant` of the client, which is `default` unless you
set another one. If your application has several tenants, build the client with `noDefaultTenant()`.
A check without a tenant then throws `IllegalArgumentException`, so you notice one that you forgot.
This does not concern `authZen()`, which never uses the default tenant. Name the tenant of an
`AuthZenResource` with `inTenant` too.

The PDP counts the roles that the user has in the tenant that you name, and does not check that the
object is in it. Take the tenant from your own data, not from the request.

Attributes in a check count for that check only, and don't change the stored user. They win over the
stored ones of the same name, but a map is merged with the stored map: a name that you leave out of
it keeps its stored value. Take attributes from data that you trust, not from what the user sends.

### Many objects

`filterObjects` returns the objects that the user may act on, with one request:

```java
List<String> readable =
        permit.filterObjects(
                alice,
                "read",
                reports,
                key -> Resource.of("document", key).inTenant("engineering"));
```

| Call | Answer |
| --- | --- |
| `check` | Whether the user may do an action on a resource |
| `bulkCheck` | The same for several checks, with one request |
| `filterObjects` | The objects that the user may do an action on |
| `checkInAllTenants` | The tenants where the user may do an action |
| `checkUrl` | Whether the user may send an HTTP request to a URL |
| `getUserPermissions` | The permissions and roles of a user |
| `getUserTenants` | The tenants where the user has a role |
| `getAuthorizedUsers` | The users who may do an action on a resource |
| `authZen()` | The same kinds of questions in the terms of the AuthZEN standard |

`getLocalRoleAssignments()` returns a page of the role assignments that the PDP container holds, and
`getAllLocalRoleAssignments()` returns all of them. Both also take options with filters. The role
assignments are not a decision, so use `check` to allow something.

[Decisions](docs/decisions.md) says how the client reads each reply of the PDP.

## Failures

**Every call that fails throws.** `false` always means that the PDP denied the action. If the PDP
can't be reached, or its reply is not a decision, `check` throws and does not return `false`.

The exceptions are unchecked, so the compiler does not remind you of them. Keep the data protected
when a check throws. To treat a failed check as a denial, catch `PermitException`:

```java
boolean mayRead(User user, Resource document) {
    try {
        return permit.check(user, "read", document);
    } catch (PermitException e) {
        logger.log(System.Logger.Level.ERROR, "Access denied, because the check failed", e);
        return false;
    }
}
```

| Exception | Meaning |
| --- | --- |
| `PermitException` | Any failed call. All exceptions below extend it. |
| `PermitApiException` | An error reply. `status()`, `code()`, `detail()` and `requestId()` describe it. `additionalInfo()` has more for some errors, such as why the API refuses a condition set. |
| `UnauthorizedException`, `ForbiddenException`, `NotFoundException`, `ConflictException`, `ValidationException`, `RateLimitedException` | A `PermitApiException` with status 401, 403, 404, 409, 422 or 429 |
| `ServerException` | A `PermitApiException` with a status from 500 |
| `PermitConnectionException` | No complete reply. The server may still have carried out the request. |
| `PermitTimeoutException` | A `PermitConnectionException`, because the call took longer than its timeout |
| `UnexpectedResponseException` | A reply that the client can't read |

A mistake in the call itself throws `IllegalArgumentException`, `IllegalStateException` or
`NullPointerException`, for example for a blank key. These are not a `PermitException`.

Before it throws, the client sends a request again up to 3 times if that is safe. Assigning a role,
creating a relationship tuple, a delete and a check are safe to repeat, also after a server error
or a lost reply. Any other `create`, an `update`, `assignPermissions`, and a call that approves,
denies or cancels a request are repeated only after status 429, when the server refused them. The
timeout is for the whole call, with all of its attempts.

If a request to delete one object by its key fails without a clear answer, and the next one finds
no such object, the delete succeeds. The client cannot tell then whether the first request worked,
or the key or the environment was wrong. Other removals, such as `unassign`, throw
`NotFoundException` in this case, although the first request may have worked. So does a delete that
the application itself tries again, for example after a timeout.

## Asynchronous and reactive code

The client has blocking calls only. To go on without the reply, make the call on another thread. This
uses an `ExecutorService` of the application, and `mayRead` from [Failures](#failures):

```java
Future<Boolean> allowed = executor.submit(() -> mayRead(alice, report));
```

- **Executor:** the client does not limit the calls at the same time, and each needs a connection. A
  pool of threads sets a limit. On Java 21 or later, `Executors.newVirtualThreadPerTaskExecutor()`
  makes each call on a virtual thread, without a limit.
- **Spring WebFlux and Reactor:** a blocking call on an event loop stops the other requests of that
  loop. Move it to a thread that may wait:
  `Mono.fromCallable(() -> mayRead(alice, report)).subscribeOn(Schedulers.boundedElastic())`.
- **Cancel:** interrupt the thread. The call then closes its connection and throws
  `PermitConnectionException`, and the thread stays interrupted. `allowed.cancel(true)` does this,
  and so does cancelling the `Mono` above, for example with `timeout`. `CompletableFuture.cancel`
  does not: the call goes on. Permit may still carry out a write that you cancel.

## Users and roles

Save a user when they log in, and give them a role in a tenant:

```java
permit.users().sync(UserCreate.builder("alice").email("alice@example.com").build());
permit.users()
        .assignRole("alice", UserRoleCreate.builder("viewer").tenant("engineering").build());
```

`sync` creates the user or updates the one with the same key. It never removes a role. The classes
that these calls take and return, such as `UserCreate`, are in `io.permit.client.model`.

A list comes as one page from `list`, or complete from `all`, which reads the next page when the loop
gets there. Each page is a call that can fail.

```java
for (UserRead user : permit.users().all()) {
    keys.add(user.key());
}
```

Both also take options, such as `UserListOptions`, with the filters and the page.

### See a change in the next check

A PDP gets each change from Permit a moment after the API call returns. A check right after a write
can still use the old data. If your application needs the change at once, send facts through the PDP
container and let it wait:

```java
Permit permit =
        Permit.builder()
                .apiKey(apiKey)
                .pdpUrl(pdpUrl)
                .factsViaPdp(true)
                .waitForSync(Duration.ofSeconds(5), SyncPolicy.FAIL)
                .build();
```

- **What goes through the PDP:** calls for users, tenants, role assignments, resource instances and
  relationship tuples, except `users().getAssignedRoles`. The container sends each one on to the API.
  All other calls go to the API directly.
- **What waits:** creating, updating or syncing a user, assigning or unassigning a role, creating a
  tenant, creating or updating a resource instance, and creating a relationship tuple. No other call
  waits. For a user with role assignments, the wait is for the user, and a role can come later. To
  wait for a role, assign it by itself.
- **If the change takes longer:** with `SyncPolicy.FAIL` the call throws a `PermitApiException` with
  status 424, although Permit has made the change. With `SyncPolicy.IGNORE` it returns as usual.
  Without a policy, the settings of the container decide. By default that is `IGNORE`.
- **Other PDPs:** the writes above reach the container, and others with the same PDP configuration.
  Except for the removal of a role, Permit does not send them to PDPs of the environment with another
  configuration, which can use the old data until they read all their data again. If you have such
  PDPs, leave `factsViaPdp` off.
- **Which environment:** always that of the API key that the container has. The scope of the client
  does not apply.
- **Which PDP:** only the container. The cloud PDP does not serve these calls.

### Another project or environment

The client acts on the project and environment of its API key. If the key can reach others,
`withScope` returns a client for one of them, on the same connections:

```java
Permit staging = permit.withScope("my-project", "staging");
UserRead alice = staging.users().get("alice");
```

**The scope is only for calls to the Permit API.** It does not change decisions: `staging.check(...)`
asks the same PDP, which decides with the data of its own environment. To check permissions in
another environment, create a client with the URL of a PDP for it.

With `factsViaPdp`, the calls for facts of a client from `withScope` throw `IllegalStateException`,
because the PDP would act on the wrong environment. Use a client without `factsViaPdp` for them.

## Examples

The client has a method for each part of the API, and each has a short program to start from. The
build runs these programs against a local server that stands in for Permit.

| | Methods, each with its example |
| --- | --- |
| People | [`users()`](src/test/java/example/UsersExample.java), [`tenants()`](src/test/java/example/TenantsExample.java), [`roleAssignments()`](src/test/java/example/RoleAssignmentsExample.java), [`groups()`](src/test/java/example/GroupsExample.java), [`userInvites()`](src/test/java/example/UserInvitesExample.java), [`userAttributes()`](src/test/java/example/UserAttributesExample.java) |
| Objects | [`resourceInstances()`](src/test/java/example/ResourceInstancesExample.java), [`relationshipTuples()`](src/test/java/example/RelationshipTuplesExample.java) |
| Policy | [`resources()`](src/test/java/example/ResourcesExample.java), [`resourceActions()`](src/test/java/example/ResourceActionsExample.java), [`resourceActionGroups()`](src/test/java/example/ResourceActionGroupsExample.java), [`resourceAttributes()`](src/test/java/example/ResourceAttributesExample.java), [`resourceRelations()`](src/test/java/example/ResourceRelationsExample.java), [`roles()`](src/test/java/example/RolesExample.java), [`resourceRoles()`](src/test/java/example/ResourceRolesExample.java), [`conditionSets()`](src/test/java/example/ConditionSetsExample.java), [`conditionSetRules()`](src/test/java/example/ConditionSetRulesExample.java), [`policyGuards()`](src/test/java/example/PolicyGuardsExample.java) |
| Account | [`projects()`](src/test/java/example/ProjectsExample.java), [`environments()`](src/test/java/example/EnvironmentsExample.java), [`apiKeys()`](src/test/java/example/ApiKeysExample.java) |
| PDPs | [`authZen()`](src/test/java/example/AuthZenExample.java), [`auditLogs()`](src/test/java/example/AuditLogsExample.java), [`pdps()`](src/test/java/example/PdpsExample.java), [`proxyConfigs()`](src/test/java/example/ProxyConfigsExample.java) |
| Permit Elements | [`elements()`](src/test/java/example/ElementsExample.java), [`elementsConfigs()`](src/test/java/example/ElementsConfigsExample.java), [`accessRequests()`](src/test/java/example/AccessRequestsExample.java) |

Some parts are early access: the API may change, and this client with it, also in a minor release.
These are `policyGuards()`, `accessRequests()`, `elementsConfigs()`, `elements()` apart from
`loginAs`, and the calls of `groups()` that list the users, roles, children or parents of a group.

## Choose a PDP

The PDP container runs next to your application. The cloud PDP, `https://cloudpdp.api.permit.io`,
needs no setup and does less:

| | Container | Cloud PDP |
| --- | --- | --- |
| `check`, `bulkCheck`, `filterObjects`, `getUserPermissions`, `getUserTenants`, `getAuthorizedUsers`, `authZen()` | Yes | Yes |
| `checkInAllTenants`, `checkUrl`, `getLocalRoleAssignments` | Yes | No. They throw `NotFoundException`. |
| Attribute-based rules (ABAC) | Yes | **No, and the reply does not say so.** A check then ignores these rules. |
| `factsViaPdp` and `waitForSync` | Yes | No. The client logs a warning when you build it. |

Use HTTPS for a PDP on another machine, because each request holds the API key.

## Settings

Set these on `Permit.builder()`. If you leave one out, `build()` reads its environment variable, and
then uses the default. `Permit.fromEnv()` is the same as `Permit.builder().build()`.

| Setting | Environment variable | Default |
| --- | --- | --- |
| `apiKey` | `PERMIT_API_KEY` | None, required |
| `apiUrl` | `PERMIT_API_URL` | `https://api.permit.io` |
| `pdpUrl` | `PERMIT_PDP_URL` | `http://localhost:7766` |
| `timeout`, or `apiTimeout` and `pdpTimeout` | | 30 seconds for a whole call |
| `retry` | | Up to 3 times. `RetryPolicy.none()` turns it off. |
| `scope` | | The project and environment of the API key |
| `defaultTenant`, or `noDefaultTenant` | | `default` |
| `context` | | None. Every decision sends it to the policy. |
| `factsViaPdp`, `waitForSync` | | Off |
| `httpClient` or `sslContext` | | A client of the JDK, with the proxy settings of the JVM |
| `logger` | | The `System.Logger` with the name `io.permit.client` |

If a PDP accepts a request and does not answer, the check waits for the whole timeout. Set a shorter
`pdpTimeout` where a user waits for the check.

The client can't change after `build()`. `withTimeout` returns another one on the same connections.

At the debug level the client logs the operation, status and duration of each attempt, and never keys,
headers or bodies. To send its log to SLF4J, add `org.slf4j:slf4j-jdk-platform-logging`.

The HTTP client of the JDK has its own logs, which the SDK does not control. In production, do not
set `jdk.httpclient.HttpClient.log` to `headers` or `all`, as a system property or in the JDK's
`conf/net.properties`: it then writes your API key to the logger `jdk.httpclient.HttpClient`. With
`requests` it writes URLs, which can hold the keys of your users. The logger
`jdk.internal.httpclient.debug` also writes URLs at the debug level, on Java 17 without any system
property.

[The HTTP client](docs/http-client.md) describes connections, closing and performance.

### Proxies, certificates and headers

**Proxy.** The client does not read the environment variables `HTTPS_PROXY` and `NO_PROXY`. Set the
system properties of the JVM instead:

```sh
java -Dhttps.proxyHost=proxy.example.com -Dhttps.proxyPort=8080 \
  '-Dhttp.nonProxyHosts=*.internal.example.com|10.*' -jar app.jar
```

`http.nonProxyHosts` names the hosts to reach without the proxy, for `https:` URLs too. For a PDP
with an `http:` URL, `http.proxyHost` and `http.proxyPort` name the proxy. By default, the JVM
reaches `localhost` without it.

A proxy that needs a password needs an `httpClient` with an authenticator, and Java 24 or later. On
Java 17 to 23, use a proxy that needs no password, or move to Java 25.

**Private certificates.** If your own certificate authority signed the certificate of the PDP, pass
an `sslContext` that trusts it, as in [this example](src/test/java/example/PrivateCertificateExample.java).
It is for the calls to the API too, so it must also trust the authorities that Java trusts.

**Headers of your own.** To send one with each request, for example to a gateway, pass an
`httpClient` that adds it, as in [this example](src/test/java/example/OwnHeadersExample.java).

An `httpClient` sends the calls to the API and to the PDP. If it has a proxy, the checks go through
it too, also to a PDP on `localhost`. It has its own TLS settings, so do not set `sslContext` with
it.

## Help

- The [API reference][reference] is the Javadoc of the newest release. IDEs show that of your
  version from its `-javadoc.jar`.
- Read the [Permit documentation][docs], or [report a bug][issues]. Report a security issue
  [privately](SECURITY.md).
- To change the SDK, see [Contributing](CONTRIBUTING.md).

Licensed under [Apache 2.0](LICENSE).

[dashboard]: https://app.permit.io/
[docs]: https://docs.permit.io/
[issues]: https://github.com/permitio/permit-java/issues
[pdp]: https://docs.permit.io/how-to/deploy/deploy-to-production/
[reference]: https://permitio.github.io/permit-java/
