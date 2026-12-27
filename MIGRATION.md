# Upgrade the Java SDK

Each change has an ID that stays the same, such as `JAVA-3-01`. Start with the section for your
current version:

- [From 2.x to 3.0](#from-2x-to-30)
- [From 1.x to 2.x](#from-1x-to-2x)
- [From 0.x to 1.x](#from-0x-to-1x)

## From 2.x to 3.0

Version 3.0 is a new artifact with a new package, so every file that uses the SDK changes. Version
2.3.0 is the last 2.x release. With 3.0.0, 2.x is deprecated and gets no more fixes.

### Before you start

1. Update to 2.3.0 and fix its deprecation warnings. The Javadoc of each deprecated member names
   the replacement, or says that there is none.
2. Run the application on Java 17 or later.
3. Read [the changes that the compiler does not find](#changes-that-the-compiler-does-not-find)
   first. Then change the dependency, and let the compiler list the rest.

You can move one file at a time. The two versions have different artifacts and packages, so an
application can use both. Each one has its own connections, and looks up the scope of the API key
itself.

An agent can apply this guide with the [migration skill][skill].

### Changes that the compiler does not find

#### JAVA-3-01 · Failed calls throw unchecked exceptions

In 2.x a failed call throws `IOException`, `PermitApiError` or `PermitContextError`, and all of them
are checked. In 3.0 it throws `PermitException`, which is a `RuntimeException`.

A `catch (IOException e)` around a call still compiles if something else in the `try` block can
throw it. It no longer runs when the PDP or the API cannot be reached. If that block denies access,
the exception now passes it and goes up to the caller.

Look at every `catch` and `throws` around a call to the SDK. Keep the operation protected when a
call fails. A call that needs a project or an environment that the client does not have throws
`IllegalStateException`, which is not a `PermitException`.

The type of an exception can also decide what a framework does. Spring, for example, rolls a
transaction back for an unchecked exception and by default not for a checked one. So a failed call in
a `@Transactional` method now undoes the changes to your database if the exception leaves the method.

2.x:

```java
try {
    return permit.api.roles.get(key).name;
} catch (PermitApiError e) {
    if (e.getResponseCode() == 404) return "";
    throw new Denied();
} catch (IOException | PermitContextError e) {
    throw new Denied();
}
```

3.0:

```java
try {
    return permit.roles().get(key).name();
} catch (NotFoundException e) {
    return "";
} catch (PermitException e) {
    throw new Denied();
}
```

[JAVA-3-12](#java-3-12--exception-types) lists the exception types.

#### JAVA-3-02 · A list has 30 items by default, not 100

In 2.x `list()`, `listTenantUsers` and `getAssignedRoles` ask for 100 items. In 3.0 `list` asks for
the default of the API, which is 30 for most lists. Code that reads one page can now see fewer
items. Use `all` to read every item, or set `perPage`. See [JAVA-3-14](#java-3-14--lists).

#### JAVA-3-03 · Numbers in attributes are not always Double

In 2.x every number in a free-form map, such as the attributes of a role, comes back as a `Double`.
Large integers lose digits. In 3.0 an integer is a `Long`, or a `BigInteger` if it does not fit, and
a number with a fraction is a `BigDecimal`. A cast to `Double` still compiles and throws
`ClassCastException`. Use `Number`. For a large integer use `longValue()` if the value is a `Long`,
and the `BigInteger` itself if it is one. If the integer does not fit, `intValue()` and
`longValue()` return another number without an error.

2.x:

```java
level = ((Double) role.attributes.get("level")).intValue();
```

3.0:

```java
Object value = role.attributes().get("level");
if (value instanceof Number number) {
    level = number.intValue();
}
```

#### JAVA-3-04 · Maps and lists of a model cannot change

In 2.x the maps and lists of a model can change. In 3.0 `put` or `add` on one that a model returns
throws `UnsupportedOperationException`. Copy it first. A builder also copies what it gets, so a
later change to your own map has no effect on the request.

#### JAVA-3-05 · A null in attributes is sent

In 2.x an attribute with the value null is left out of the request. In 3.0 it is sent as null. The
same applies to the context of a decision. In a check, 2.x therefore used the stored value of the
attribute, and in 3.0 the null takes its place. Remove the entry if the PDP or the API must not get
it. A check then uses the stored value again.

#### JAVA-3-06 · Attributes take only JSON types

In 2.x an attribute can be any object, and Gson chooses its form. A `Date`, for example, is sent as
a text that depends on the locale of the machine. In 3.0 an attribute is text, a number, a boolean, a
`List`, a `Map` or null. The builder throws `IllegalArgumentException` for any other type. Convert the
value first, for example with `Instant.toString()`. Convert a `Set` or an array to a `List`. The same
applies to the context of a decision.

In the attributes of an object that you create or change, such as a user, a number must be from -2^63
to 2^64-1. For any other number, the builder throws `IllegalArgumentException`. Send it as text.

#### JAVA-3-07 · Time limits and retries

In 2.x connecting and each wait for data can take 10 seconds, or longer for facts that wait for the
PDP, with no limit for the whole call. In 3.0 the whole call has one limit, 30 seconds by default,
which includes the retries. Set it with `timeout`, `apiTimeout` or `pdpTimeout`.

In 3.0 the client sends a request again up to 3 times. After status 429 it does this for every
request except `rotateSecret` of an API key, which is never sent again. After status 500, 502, 503
or 504 or a lost connection it does so only if sending twice is safe. That includes assigning roles
and creating relationship tuples. It excludes any other `create`, an `update`, `assignPermissions`,
copying an environment, and approving, denying or cancelling an access request or operation
approval.

If the server acted on a removal and the reply was lost, the second attempt finds nothing. A delete
of one object by its key or ID then succeeds, and so does `tenants().removeUser`. They also succeed
then if the key or the environment was wrong, because the client cannot tell the difference. Other
removals, such as `unassign`, can throw `NotFoundException`. If no earlier attempt can have worked,
every delete of a missing object throws it.

Code that tries a failed delete or unassign again later must take this exception as done, or it
never ends. In the same way, `created()` of a user `sync` can be false for a new user, see
[JAVA-3-31](#java-3-31--users-tenants-and-role-assignments), and the count of
`roleAssignments().bulkAssign` can leave out new assignments. Turn retries off with
`retry(RetryPolicy.none())`.

A decision is safe to send twice, so `check` and the other decisions are sent again too. If the PDP
does not work, they take longer to throw than in 2.x. Set a short `pdpTimeout` if the application must
know sooner.

#### JAVA-3-37 · An interrupt ends a call

In 2.x a call can go on waiting for its reply after an interrupt of the thread, for example a check
with a PDP container at an `http://` address. In 3.0 every call ends at once with a
`PermitConnectionException`, and the thread stays interrupted. The wait before another attempt ends
in the same way. A call on a thread that is already interrupted throws before anything is sent.

`Future.cancel(true)` and `shutdownNow()` of an executor interrupt a thread. If your code can do
this during a call, check what it does with the exception:

- After an interrupt, the exception does not mean that the PDP or the API cannot be reached. Look at
  `Thread.currentThread().isInterrupted()` before you count or report a failure.
- Do not make the call again on this thread. It throws as long as the thread is interrupted.
- Permit may still carry out a write that is interrupted.

#### JAVA-3-08 · Environment variables set what the builder does not

2.x reads no environment variables. In 3.0 the builder takes the API key, the API URL and the PDP URL
from `PERMIT_API_KEY`, `PERMIT_API_URL` and `PERMIT_PDP_URL` if you do not set them. Check that these
variables hold the right values where the application runs.

#### JAVA-3-09 · IDs of action groups have no dashes

In 2.x the IDs of a `ResourceActionGroupRead` are `UUID` values, which print with dashes. In 3.0 every
ID is a `String` as the API sends it, usually 32 digits without dashes. If you stored the old text, it
is not equal to the new one. Remove the dashes before you compare. The API accepts both forms.

#### JAVA-3-10 · Libraries that the SDK no longer brings

3.0 uses the HTTP client of the JDK, and does not bring OkHttp, Gson, SLF4J or Logback. If the
application uses one of them, declare it. Without Logback an application can lose its log output.
Settings made for OkHttp have no effect on 3.0. For a proxy, a private certificate authority or your
own HTTP client, use `httpClient` or `sslContext` on the builder.

A proxy that needs a password works from Java 24 on: give `httpClient` a client with an
authenticator. On Java 17 to 23, `build()` refuses such a client, because the JDK would not send the
API key. Use a proxy that needs no password there, or move to Java 25.

OkHttp tries every address of a host name, and the client of the JDK only the first one. If the name
of your PDP has several addresses, calls can fail while one of them works. See
[A host with several addresses](docs/http-client.md#a-host-with-several-addresses).

The SDK logs to the `System.Logger` with the name `io.permit.client`. To send these lines to SLF4J,
add `org.slf4j:slf4j-jdk-platform-logging`.

Remove what the build has only because of the libraries of 2.x, such as Gson as `compileOnly` or a
version constraint for Guava. If Gradle verifies checksums, also delete the entries of the libraries
that are gone from `gradle/verification-metadata.xml`, because Gradle does not remove them.

#### JAVA-3-34 · Keys with special characters

Many calls put the key of an object into the path of the URL, such as `users().get(key)` and
`users().sync(user)`. 3.0 encodes the key there, and 2.2.5 and earlier do not. Pass keys without
encoding them. A key that your code percent-encodes itself, such as `a%20b`, is now encoded twice and
names another object.

These calls throw `IllegalArgumentException` before anything is sent if a key is blank, is `.` or
`..`, holds one of these between backslashes, such as `a\..\b`, or holds a slash. With
`factsViaPdp(true)`, calls for facts also refuse a key that holds any backslash, `?`, `#`, a control
character or a percent escape such as `%20`, or that ends with a semicolon. The project and the
environment of `scope` and `withScope` follow the stricter rule too. 2.3.0 has almost the same rules.

To read, change or delete an object whose key has a slash, pass its ID where the Javadoc says "key or
ID". Lists return it. Keys that a call sends in the body, such as those of a decision, can hold these
characters.

#### JAVA-3-20 · The shared context reaches every decision

In 2.x the shared context is the `contextStore` of an `Enforcer`. In 3.0 it is a setting of the client.
Three things change:

- 2.x sends it only with `check` and `checkInAllTenants`. 3.0 also sends it with `bulkCheck`,
  `checkUrl`, `getUserTenants`, `getUserPermissions` and `filterObjects`.
- If the shared context and the call both have a map under one name, 2.x sends only the map of the
  call. 3.0 merges the two maps, at every depth. For other values the call wins, as in 2.x.
- The shared context cannot change after `build()`.

If a policy reads the context, check that these decisions are still what you expect. To send exactly
what 2.x sends, set no context on the client, and pass the whole context with each call that needs it.

2.x:

```java
Enforcer enforcer = new Enforcer(config);
enforcer.contextStore.add(shared);
```

3.0:

```java
Permit permit = Permit.builder().apiKey(apiKey).pdpUrl(pdpUrl).context(shared).build();
```

#### JAVA-3-33 · checkInAllTenants sends no tenant in the context of the resource

This concerns only applications with a custom policy that reads `input.resource.context.tenant` in
this call. The policies that Permit generates do not read it.

2.x copies the tenant of the resource, or the default tenant, into the context of the resource as
`tenant`. The PDP decides once for each tenant and replaces only `input.resource.tenant`, so the
copy names the same tenant every time. In 3.0 `checkInAllTenants` does not send the copy. `check`
and `bulkCheck` still do.

Read `input.resource.tenant` in the policy. If the policy needs the old value, put `tenant` into the
context of the resource yourself, with `withContext`.

#### JAVA-3-36 · checkInAllTenants leaves out tenants that deny

The PDP can answer `checkInAllTenants` with an entry that has `"allow": false`. 2.2.5 and earlier
return the tenant of every entry. 2.3.0 and 3.0 return only the tenants whose entry has
`"allow": true`, so the list can be shorter.

An entry without a valid `allow` or `tenant` makes the whole call throw, in 3.0 with
`UnexpectedResponseException`. Add both to the fake replies of your tests.

#### JAVA-3-21 · Blank keys and empty filters throw

In 3.0 these values throw `IllegalArgumentException` before anything is sent:

- a blank key of a user, resource or tenant, and a blank action, HTTP method or URL
- an empty list in `withTenants`, `withResources` or `withResourceTypes` of a permissions query

A null throws `NullPointerException`. Neither is a `PermitException`, so a `catch (PermitException e)`
does not handle it. Check values that come from a request before you use them.

Leave a filter out only to list the permissions for everything. If your list of tenants is empty
because the user may see none, do not make the call.

`build()` also throws `IllegalArgumentException` for settings that 2.x accepts, so the application can
fail when it starts:

- an empty API key, or one with a space or a line break
- a wait for the PDP without `factsViaPdp(true)`. 2.x ignores `withFactsSyncTimeout` if
  `withProxyFactsViaPdp(true)` is missing. Leave out `waitForSync`, or set both.
- a URL whose host name has an underscore, such as `http://permit_pdp:7000`
- a URL that holds a user name, a password, a query or a fragment

In Docker Compose the host name is the name of the service. Rename the service, or keep its name and
add a network alias without an underscore. Then use `http://permit-pdp:7000` as the PDP URL:

```yaml
services:
  permit_pdp:
    image: permitio/pdp-v2:latest
    networks:
      default:
        aliases:
          - permit-pdp
```

#### JAVA-3-35 · A blank resource key is not a check of the type

2.2.5 and earlier drop the blank key of `Resource.fromString("document:")`, and ask about the whole
type `document`. An application that builds this text from an empty ID gets the answer to another
question. 2.3.0 throws `IllegalArgumentException`, and so does `Resource.of("document", "")` in 3.0.

A null key still means the whole type in 2.3.0, as in `withKey(null)`. In 3.0
`Resource.of("document", null)` throws `NullPointerException`. Use `Resource.of("document")` where you
mean the type, and refuse a request without an ID before the check.

#### JAVA-3-22 · The type and the key of a resource are separate

In 2.x `Resource.fromString` takes a type, or a type and a key in one text. In 3.0 `Resource.of(type)`
takes only a type, and throws `IllegalArgumentException` if the text holds a colon. The compiler does
not find this when you replace one method with the other. Use `Resource.of(type, key)` for one object.
There the key can hold a colon.

2.x:

```java
Resource budget = Resource.fromString("document:budget");
```

3.0:

```java
Resource budget = Resource.of("document", "budget").inTenant("acme");
```

A resource without `inTenant` is in the default tenant of the client, as in 2.x. On a client with
`noDefaultTenant()`, which replaces `withUseDefaultTenantIfEmpty(false)`, `check`, `bulkCheck`,
`filterObjects` and `getAuthorizedUsers` throw `IllegalArgumentException` for such a resource and
send nothing. Name the tenant of each resource with `inTenant`. `checkInAllTenants` needs no tenant.

In 2.x `withUseDefaultTenantIfEmpty(false)` also turns off `withDefaultTenant`, in any order. In 3.0
the last of `noDefaultTenant()` and `defaultTenant(tenant)` counts, so call only one of them.

#### JAVA-3-23 · The first and last name of a user reach your policy code

2.x sends the names of the user of a decision as `firstName` and `lastName`, which the PDP drops. 3.0
sends `first_name` and `last_name`, which the PDP passes to the policy. The rules that Permit
generates do not use them. If your own policy code reads them, its decisions can change.

#### JAVA-3-24 · The text of a user, a resource or a model is only for logs

In 2.x `User.toString()` returns the key, and `Resource.toString()` returns a text such as
`document:budget`. In 3.0 both return a description for logs. Code that joins a user into a text, for
example as the key of a cache, still compiles. Use `user.key()`, `resource.type()` and
`resource.key()`.

The text of a 3.0 model leaves data out. It shows `[REDACTED]` in place of names and email addresses
of people, attributes, settings, the context and other free-form data. Do not read values from
`toString()`, also not in a test. The methods of the model, such as `email()` and `attributes()`,
return everything.

#### JAVA-3-27 · Models are not for JSON libraries

In 2.x a model has Gson annotations, so an application can write it as JSON, for example to answer a
browser. The models of 3.0 have no annotations, and what a JSON library makes of them is not defined.
It can fail, or write other names. Copy the values that you need into a class of your own.

Look at the result of `elements.loginAs` first, because applications often send it to a browser. See
[JAVA-3-28](#java-3-28--elements-login).

#### JAVA-3-30 · Facts through the PDP in another scope throw

This concerns applications that use `withProxyFactsViaPdp(true)`. The PDP reads and writes facts in
the environment of its own API key. In 2.x another context has no effect on these calls. In 3.0 a call
for facts throws `IllegalStateException` on a client that came from `withScope`. Use a client without
`factsViaPdp` for the facts of another environment.

#### JAVA-3-32 · A builder does not take null

In 2.x a null in a model, such as `withEmail(null)`, is left out of the request, and a null filter of a
list matches everything. In 3.0 every method of a builder throws `NullPointerException` for a null. Call
it only if there is a value. This applies to models and to the options of lists.

2.x:

```java
permit.api.users.update("john", new UserUpdate().withEmail(email).withFirstName(firstName));
```

3.0:

```java
UserUpdate.Builder update = UserUpdate.builder();
if (email != null) update.email(email);
if (firstName != null) update.firstName(firstName);
permit.users().update("john", update.build());
```

The filters of a list also throw `IllegalArgumentException` for a blank text, which 2.x sends to the
API. In 3.0.0 only some of them do. If a blank text means "all" in your application, leave the filter
out. The `search` of `UserListOptions` can be empty, which does not filter. The `role` of
`UserListOptions` and `TenantUserListOptions` can be empty, which lists the users without a role,
and so can the value of an attribute filter. An empty list of users, roles or tenants in
`RoleAssignmentListOptions` does not filter, so it lists the assignments of all.

To clear a field, see [JAVA-3-16](#java-3-16--clear-a-field-in-an-update).

### Setup

#### JAVA-3-11 · Artifact, package and Java version

| | 2.x | 3.0 |
| --- | --- | --- |
| Artifact | `io.permit:permit-sdk-java` | `io.permit:permit-java` |
| Client | `io.permit.sdk` | `io.permit.client` |
| Models | `io.permit.sdk.openapi.models` | `io.permit.client.model` |
| Java | 8 | 17 |

Both are in the repository `https://maven.permit.io`. See the [install instructions](README.md#install).

#### JAVA-3-12 · Exception types

| 2.x | 3.0 |
| --- | --- |
| `PermitApiError` | `PermitApiException`, or its subclass for the status |
| `PermitApiError.getResponseCode()` | `PermitApiException.status()` |
| `PermitApiError.getRawResponse()`, `getErrorObject()` | `code()`, `detail()`, `requestId()` and `additionalInfo()`. The value of `error_code` is `code()`, and that of `additional_info` is `additionalInfo()`. The raw body is not available. |
| `IOException` | `PermitConnectionException`, or its subclass `PermitTimeoutException` |
| `JsonSyntaxException` for a reply that is not valid | `UnexpectedResponseException` |
| None. A field that is missing in a reply is null. | `UnexpectedResponseException`, if the API always sends the field. A fake server in a test has to send complete objects, not `{}`. |
| `PermitContextError`, because the lookup of the API key failed | The exception of that lookup, such as `UnauthorizedException` |
| `PermitContextError`, because the call needs a project or an environment | `IllegalStateException` |
| `PermitContextError`, because the level of the API key is too low | The client does not check the level. It sends the call and throws the exception of the reply, such as `ForbiddenException`. |
| `PermitContextChangeError` | None. `withScope` does not check the API key. The first call in the scope fails if the key has no access. |

The subclasses of `PermitApiException` are `UnauthorizedException` (401), `ForbiddenException` (403),
`NotFoundException` (404), `ConflictException` (409), `ValidationException` (422),
`RateLimitedException` (429) and `ServerException` (500 to 599).

The text of the messages is not the same as in 2.x, and can change. Do not compare it, also not in a
test. Use the type of the exception, `status()` and `code()`.

`IllegalStateException` and `IllegalArgumentException` mean that the call itself is wrong. They are
not a `PermitException`.

#### JAVA-3-13 · Client and configuration

2.x:

```java
PermitConfig config = new PermitConfig.Builder(apiKey)
        .withPdpAddress("http://localhost:7766")
        .build();
Permit permit = new Permit(config);
```

3.0:

```java
Permit permit =
        Permit.builder()
                .apiKey(apiKey)
                .pdpUrl("http://localhost:7766")
                .timeout(Duration.ofSeconds(10))
                .build();
```

Create one client for the application and keep it. The client of 2.x has no `close()`. Close the one
of 3.0 when the application stops, which ends its calls and closes its connections:

- Spring does this for a client that an `@Bean` method returns.
- A client that you forget to close does not keep the JVM running. But if you create clients again
  and again, such as one for each test, close each of them. Each has its own connections and threads.
- A client from `withScope` or `withTimeout` needs no `close()`. It uses the connections of the client
  from `build()`, and ends with that one.
- An `HttpClient` that you pass to `httpClient` stays open.

| 2.x, on `PermitConfig.Builder` | 3.0, on `Permit.builder()` |
| --- | --- |
| `new PermitConfig.Builder(key)` | `apiKey(key)` |
| `withPdpAddress(url)` | `pdpUrl(url)` |
| `withApiUrl(url)` | `apiUrl(url)` |
| `withContext(context)` | `scope(project, environment)` |
| `PermitContext.Builder` with `withEnvironment`, `withProject` or `withOrganization` | None. Give the project and the environment to `scope`. For a project alone, the environment is null. For the organization, leave `scope` out. |
| `withProxyFactsViaPdp(true)` | `factsViaPdp(true)` |
| `withFactsSyncTimeout(5)` | `waitForSync(Duration.ofSeconds(5))` |
| `withFactsSyncTimeoutPolicy(policy)` | `waitForSync(wait, policy)`, with `SyncPolicy.FAIL` or `SyncPolicy.IGNORE` |
| `FactsSyncTimeoutPolicy.fromString(text)` | `SyncPolicy.valueOf(text)`, which takes only `FAIL` and `IGNORE` in capital letters |
| `withDefaultTenant(tenant)` | `defaultTenant(tenant)` |
| `withUseDefaultTenantIfEmpty(false)` | `noDefaultTenant()`. A call without a tenant then throws, see [JAVA-3-22](#java-3-22--the-type-and-the-key-of-a-resource-are-separate). |
| `withDebugMode(true)` | None. Turn on the debug level of the logger `io.permit.client`. |
| `withOpaAddress` | None |
| `withLogLevel`, `withLogLabel`, `withLogAsJson` | None. 2.x does not read them. |
| `withAutoMappingEnable`, `withAutoMappingIgnoredUrlPrefixes`, `withAutoMappingReviewMode` | None. 2.x does not read them. |

2.x sends the wait of `withFactsSyncTimeout` with every call, but the PDP uses it only for some writes:
to create, update or sync a user, to assign or unassign one role, to create a tenant, to create or
update a resource instance, and to create a relationship tuple. 3.0 sends it only with these. Deletes and
bulk calls do not wait in either version. `waitForSync` on a service, such as
`permit.users().waitForSync(wait)`, returns a copy that throws `IllegalStateException` for a call that
cannot wait.

With `factsViaPdp(true)`, 3.0 does not look up the scope of the API key before a call for facts. A test
that refuses the key only in that lookup has to refuse the call itself.

The client cannot change after `build()`. In place of `setContext` and the `set...LevelContext`
methods, `withScope` returns another client on the same connections. It takes no organization, because
the API key has only one. So the first value is the project, not the organization as in 2.x.

To read the project and the environment, use `permit.getScope()` in place of `config.getContext()`. It
returns a `Scope` in place of the `PermitContext`, and looks the two up if needed, so it can throw. The
organization, `ApiKeyLevel`, `ApiContextLevel` and the getters of `PermitConfig` have no replacement.

In place of `getContextLevel()`, look at the scope. `environment()` is null for the API key of a
project, and `project()` is null too for the API key of an organization. On a client that was built
without `scope`, this also replaces `getPermittedAccessLevel()` and `getApiKeyLevel()`.

2.x:

```java
permit.config.getContext().setEnvironmentLevelContext(organization, "my-project", "staging");
RoleRead[] roles = permit.api.roles.list();
```

3.0:

```java
Permit staging = permit.withScope("my-project", "staging");
List<RoleRead> roles = staging.roles().list().items();
```

### Decisions

#### JAVA-3-25 · Checks and permissions

`check`, `checkUrl`, `checkInAllTenants` and `getUserTenants` keep their names and the order of their
parameters. In 3.0 `false` always means that the PDP denied the action. Every call that fails throws,
and there is no fallback value. To deny when the PDP cannot answer, catch `PermitException`.
[Decisions](docs/decisions.md) lists what each reply of the PDP means.

2.x:

```java
HashMap<String, Object> attributes = new HashMap<>();
attributes.put("department", "finance");
User user = new User.Builder("john").withFirstName("John").withAttributes(attributes).build();
Resource budget = new Resource.Builder("document").withKey("budget").withTenant("acme").build();
boolean allowed = permit.check(user, "read", budget);
```

3.0:

```java
User user = User.of("john").withFirstName("John").withAttribute("department", "finance");
Resource budget = Resource.of("document", "budget").inTenant("acme");
boolean allowed = permit.check(user, "read", budget);
```

| 2.x | 3.0 |
| --- | --- |
| `User.fromString(key)`, `new User.Builder(key)` | `User.of(key)` |
| `User.Builder.withRoleAssignments(roles)` | None. The PDP does not read it. To store roles, use `UserCreate`. |
| `getKey()`, `getEmail()` and the other getters | `key()`, `email()` and so on |
| `Resource.fromString(type)`, `new Resource.Builder(type)` | `Resource.of(type)`. See [JAVA-3-22](#java-3-22--the-type-and-the-key-of-a-resource-are-separate). |
| `Resource.normalize(config)` | None. The client uses its default tenant for a resource without one. |
| `Context` | Any `Map` with texts as keys |
| `new CheckQuery(user, action, resource, context)` | `CheckRequest.of(user, action, resource).withContext(context)` |
| `bulkCheck` returns `boolean[]` | It returns `List<Boolean>`. `filterObjects` returns the allowed objects. |
| `GetUserPermissionsQuery` | `UserPermissionsQuery` |
| `UserPermissions` | `Map<String, ObjectPermissions>` |
| `getUserPermissionsFromOPA` | None. Use `getUserPermissions`, which asks the PDP. |
| `UserPermissionsOpa` | None. Use the `Map<String, ObjectPermissions>` that `getUserPermissions` returns. |
| `new Enforcer(config)` | `Permit`. See [JAVA-3-20](#java-3-20--the-shared-context-reaches-every-decision). |
| `ContextStore.registerTransform`, `transform` | None. Pass the final context to the call. |
| `ContextStore.getDerivedContext(context)` | None. Set the shared context with `Permit.builder().context(shared)`. The client merges it with the context of each call. See [JAVA-3-20](#java-3-20--the-shared-context-reaches-every-decision). |
| `IEnforcerApi` | None. `Permit` is final, so use your own interface where tests need a fake. |

Users, resources and queries cannot change. Each `with` method returns a new one, so use its result.

2.x:

```java
UserPermissions permissions = permit.getUserPermissions(
        new GetUserPermissionsQuery(user, Arrays.asList("acme"), Arrays.asList("__tenant")));
List<String> inAcme = permissions.get("__tenant:acme").permissions;
```

3.0:

```java
Map<String, ObjectPermissions> permissions =
        permit.getUserPermissions(
                UserPermissionsQuery.of(user)
                        .withTenants(List.of("acme"))
                        .withResourceTypes(List.of("__tenant")));
List<String> inAcme = permissions.get("__tenant:acme").permissions();
```

### Calls and models

#### JAVA-3-14 · Lists

In 2.x a list is an array with one page. In 3.0 `list` returns a `Page`, and `all` returns a `Paged`,
which reads the pages while a loop or a stream needs them. Each page is a call that can fail.

2.x:

```java
for (RoleRead role : permit.api.roles.list()) {
    names.add(role.name);
}
```

3.0:

```java
for (RoleRead role : permit.roles().all()) {
    names.add(role.name());
}
```

`list` and `all` need no options. `list(page, perPage)` becomes `list` with
`ListOptions.builder().page(page).perPage(perPage).build()`.
Lists with filters have their own options, such as `RoleListOptions`, and take the `ListOptions` in
`page`. `Page.totalCount()` can be null. If the options have `includeTotalCount`, set it to true to get
the count.

`all` reads until a page is empty, so it makes one call more than there are pages. A fake server in
a test has to answer `page=2` with an empty list.

#### JAVA-3-15 · Models

In 2.x a model has public fields and a constructor. In 3.0 a reply has methods, and a request has a
builder that takes the required values first.

2.x:

```java
HashMap<String, ActionBlockEditable> actions = new HashMap<>();
actions.put("read", new ActionBlockEditable());
ResourceRead document = permit.api.resources.create(
        new ResourceCreate("document", "Document", actions).withDescription("A document"));
String id = document.id;
```

3.0:

```java
ResourceRead document =
        permit.resources()
                .create(
                        ResourceCreate.builder(
                                        "document",
                                        "Document",
                                        Map.of("read", ActionBlockEditable.builder().build()))
                                .description("A document")
                                .build());
String id = document.id();
```

- A method whose result can be null has the annotation `@Nullable`, and its Javadoc says when. For
  example, `RoleRead.attributes()` can be null.
- Dates are `Instant`, not `Date`.
- Every ID is a `String`. In 2.x some are `UUID`, and `getById` takes a `UUID`.
- Methods take a `List` or a `Map`, not an `ArrayList` or a `HashMap`.
- A request cannot be read or changed after `build()`. Keep a key that you need again in a variable of
  your own. To send two similar requests, keep the builder.
- The classes for free-form data, such as `Attributes` and `Settings`, are a `Map`.
- These fields have another name:

| 2.x | 3.0 |
| --- | --- |
| `_extends` of a role | `extendedRoles` |
| `when` of a derived role or its rule | `settings` |
| `_new` of an `EnvironmentCopyTarget` | `newEnvironment` |
| `targetEnv` of an `EnvironmentCopy` | The value that `EnvironmentCopy.builder` takes |

- These models have another name:

| 2.x | 3.0 |
| --- | --- |
| `DerivedRoleSettings` | `RoleDerivationSettings` |
| `EmbeddedLoginRequestOutput` | `ElementsLogin` |
| `EnvironmentCopy.ConflictStrategy` | `EnvironmentCopyConflictStrategy` |
| `EnvironmentStats` | `EnvironmentWithStatistics` |
| `GroupRead` | `GroupWithMembers`. The `GroupRead` of 3.0 has no users and roles. See [JAVA-3-29](#java-3-29--groups-projects-environments-instances-and-tuples). |
| `PDPConfigRead` | `PdpConfigRead` |
| `Statistics` | `EnvironmentStatistics` |
| `UserInTenant.UserStatus` | `UserStatus` |

- `OrganizationCreate` has no replacement. No call of 2.x takes it, so remove it.

#### JAVA-3-16 · Clear a field in an update

In 2.x a null in an update is left out, so an update cannot clear a field. In 3.0 a setter does not take
null, and a field that the API can clear has a `clear` method.

3.0:

```java
permit.resources().update("document", ResourceUpdate.builder().clearDescription().build());
```

#### JAVA-3-17 · Enums are open

In 2.x `AttributeType` and the other enums are Java enums, and a value that the SDK does not know
becomes null. In 3.0 they are classes with constants. A new value keeps its text in `value()`, and
`isKnown()` is false. Use `equals` in place of `switch`, and handle values that you do not know.

`fromValue(text)` is `of(text)`. In 2.x it throws `IllegalArgumentException` for an unknown value. `of`
accepts every text, so check `isKnown()` if the text comes from a user.

#### JAVA-3-18 · Resources, roles and condition sets

The groups of `permit.api` are methods of the client. Their types end in `Service`, so `RolesApi` is
`RolesService`. Get them from the client, because they have no public constructor. `ApiClient`, the type
of `permit.api`, has no replacement. Pass the client or one of its services instead.

| 2.x | 3.0 |
| --- | --- |
| `permit.api.resources` | `permit.resources()` |
| `permit.api.resourceActions` | `permit.resourceActions()` |
| `permit.api.resourceActionGroups` | `permit.resourceActionGroups()` |
| `permit.api.resourceAttributes` | `permit.resourceAttributes()` |
| `permit.api.resourceRelations` | `permit.resourceRelations()` |
| `permit.api.resourceRoles` | `permit.resourceRoles()` |
| `permit.api.roles` | `permit.roles()` |
| `permit.api.conditionSets` | `permit.conditionSets()` |
| `permit.api.conditionSetRules` | `permit.conditionSetRules()` |

`get`, `create`, `update`, `replace`, `delete`, `assignPermissions` and `removePermissions` keep their
names and the order of their parameters. These calls change:

| 2.x | 3.0 |
| --- | --- |
| `getByKey(key)`, `getById(id)` | `get(keyOrId)` |
| `conditionSetRules.list(userSet, permission, resourceSet)` | `conditionSetRules().list(options)`, with `ConditionSetRuleListOptions` |
| `conditionSetRules.create(rule)` returns one rule | It returns a `List`, which can be empty. |
| `autogenerated` of `ConditionSetCreate` and `ConditionSetRead` | None. The API refuses `true` in a new set, and it is `false` in every reply. |

3.0:

```java
List<ConditionSetRuleRead> rules =
        permit.conditionSetRules()
                .create(
                        ConditionSetRuleCreate.builder("staff", "document:read", "drafts")
                                .build());
```

The deprecated methods of `permit.api` itself are gone:

| 2.x, on `permit.api` | 3.0 |
| --- | --- |
| `getUser`, `syncUser`, `deleteUser` | `users().get`, `users().sync`, `users().delete` |
| `getTenant`, `createTenant`, `updateTenant`, `deleteTenant` | `tenants().get`, `tenants().create`, `tenants().update`, `tenants().delete` |
| `getRole` | `roles().get` |
| `assignRole`, `unassignRole`, `getAssignedRoles` | The same names on `users()`. See [JAVA-3-31](#java-3-31--users-tenants-and-role-assignments). |
| `getAssignedRolesInAllTenants(user)` | `users().getAssignedRoles(user)` |

#### JAVA-3-28 · Elements login

`permit.elements.loginAs` is `permit.elements().loginAs`, with the same parameters. It returns an
`ElementsLogin` in place of the `EmbeddedLoginRequestOutput`. The URL and the tokens are a `Secret`,
which does not print its value. Read it with `reveal()`, and do not log it. `ElementsLoginResult` and
its map `content` are gone. The only entry of the map, `url`, is the `redirectUrl()`.

As in 2.x, a login that Permit refuses can return a result with an `error` and not throw.

The models of 3.0 are not for a JSON library, so your login route writes the body for the browser. What
it returns depends on the login method that the browser uses:

| Login method | Your route returns |
| --- | --- |
| `cookie` | A redirect to `redirectUrl()` |
| `bearer` or `header` | `{"url": "..."}` with `redirectUrl()`, as `content` in 2.x |
| `supportsPrivateBrowser` | `{"url": "..."}` with `elementsToken()` |

`Secret` is `io.permit.client.model.Secret`.

| JSON name in 2.x | 3.0 | Type |
| --- | --- | --- |
| `redirect_url`, `content.url` | `redirectUrl()` | `Secret` |
| `token` | `token()` | `Secret` or null |
| `error` | `error()` | `String` or null |
| `error_code` | `errorCode()` | `Long` or null |
| `extra` | `extra()` | `String` or null |
| None | `elementsToken()` | `Secret` or null |

2.x:

```java
EmbeddedLoginRequestOutput login = permit.elements.loginAs("john", "acme");
if (login.error != null) throw new Denied();
String url = login.redirectUrl;
```

3.0:

```java
ElementsLogin login = permit.elements().loginAs("john", "acme");
if (login.error() != null) throw new Denied();
String url = login.redirectUrl().reveal();
```

#### JAVA-3-29 · Groups, projects, environments, instances and tuples

| 2.x | 3.0 |
| --- | --- |
| `permit.api.groups` | `permit.groups()` |
| `permit.api.projects` | `permit.projects()` |
| `permit.api.environments` | `permit.environments()` |
| `permit.api.resourceInstances` | `permit.resourceInstances()` |
| `permit.api.relationshipTuples` | `permit.relationshipTuples()` |

`getByKey` and `getById` become `get` here too.

Both versions have a `GroupRead`, but not the same one. The `GroupRead` of 2.x is the
`GroupWithMembers` of 3.0. The `GroupRead` of 3.0 has no users and no assigned roles. Code that
keeps the name `GroupRead` for the result of `list` or `get` compiles until it reads one of them.

These calls change:

| 2.x | 3.0 |
| --- | --- |
| `groups.list()`, `get(group)` return a `GroupRead` with `users` and `assignedRoles` | They return a `GroupRead` without them. Use `allUsers(group)` for the users. To review or remove the access of a group, read `relationshipTuples().all(options)` with the group as the `subject` of the options, such as `group:support`. |
| `groups.create(group)`, `assignUserToGroup`, `assignRoleToGroup` return a `GroupRead` | They return a `GroupWithMembers`, which has `users()` and `assignedRoles()`. |
| `groups.assignUserToGroup(user, group, tenant)`, `removeUserFromGroup(user, group, tenant)` | The same, with a `GroupAssignUser` in place of the tenant |
| `environments.copy(project, environment, copy)` | The same. For a copy that takes longer than the timeout of the client, use `startCopy` and `getCopyResult`. |
| `new ResourceInstanceCreate(key, resource).withTenant(tenant)` | `ResourceInstanceCreate.builder(key, resource, tenant)` |
| `relationshipTuples.list(subject, relation, object)` | `relationshipTuples().list(options)` or `all(options)`, with `RelationshipTupleListOptions` |
| The field `object` of a tuple | `objectKey()` |

The values that a builder takes have the same order as in the constructor of 2.x.

2.x:

```java
permit.api.groups.assignUserToGroup("john", "support", "acme");
permit.api.groups.assignRoleToGroup(
        "support", new GroupAddRole("editor", "budget", "document", "acme"));
```

3.0:

```java
permit.groups()
        .assignUserToGroup("john", "support", GroupAssignUser.builder("acme").build());
permit.groups()
        .assignRoleToGroup(
                "support",
                GroupAddRole.builder("editor", "budget", "document", "acme").build());
```

To list relationship tuples:

2.x:

```java
for (RelationshipTupleRead tuple :
        permit.api.relationshipTuples.list(null, null, "document:budget")) {
    subjects.add(tuple.subject);
}
```

3.0:

```java
RelationshipTupleListOptions options =
        RelationshipTupleListOptions.builder().objectKey("document:budget").build();
for (RelationshipTupleRead tuple : permit.relationshipTuples().all(options)) {
    subjects.add(tuple.subject());
}
```

#### JAVA-3-31 · Users, tenants and role assignments

| 2.x | 3.0 |
| --- | --- |
| `permit.api.users` | `permit.users()` |
| `permit.api.tenants` | `permit.tenants()` |
| `permit.api.roleAssignments` | `permit.roleAssignments()` |

`getByKey` and `getById` become `get` here too. These calls change:

| 2.x | 3.0 |
| --- | --- |
| `users.sync(user)` returns a `CreateOrUpdateResult` with `getResult()` and `wasCreated()` | It returns a `UserSyncResult` with `user()` and `created()` |
| `users.sync(user)` with the `User` of a decision | None. Build a `UserCreate`. |
| `users.assignRole(user, role, tenant)` | `users().assignRole(user, assignment)`, with `UserRoleCreate` |
| `users.unassignRole(user, role, tenant)` | `users().unassignRole(user, assignment)`, with `UserRoleRemove` |
| `users.getAssignedRoles(user)` returns one page | It returns a `Paged` with all of them. To read one page, use `roleAssignments().list(options)`. |
| `users.getAssignedRoles(user, null, page, perPage)` for all tenants | `users().getAssignedRoles(user)` |
| `new RoleAssignmentRemove(role, user).withTenant(tenant)` | `RoleAssignmentRemove.builder(role, user, tenant)` |
| `roleAssignments.bulkAssign(assignments)` | The same. A user that does not exist still makes it fail, unless you pass another `MissingUserPolicy`. The counts of the reports are `long`. |
| `roleAssignments.list(user, tenant, role)` | `roleAssignments().list(options)` or `all(options)`, with `RoleAssignmentListOptions`. Leave a filter out where 2.x takes null. |
| `users.list()` and `tenants.listTenantUsers(tenant)` return a `PaginatedResultUserRead` with `data` and `totalCount` | `list()` and `listTenantUsers(tenant)` return a `Page` with `items()` and `totalCount()`. To read every user, use `all()` and `allTenantUsers(tenant)`. There is no `pageCount`. |

`sync` is sent again after a lost reply. If the first request created the user, `created()` is then
false. Do not rely on it for a step that must not be missed, such as a welcome message or a first role.
Keep a record of that step in your own data.

`roleAssignments().assign` returns the existing assignment if the user already has the role there. Two
calls for the same assignment at the same moment can still throw `ConflictException`, so keep the code
that handles status 409 if your program can do that. The call also throws it if the resource instance
is in another tenant.

`getAssignedRoles` asks the Permit API and not the PDP, also with `factsViaPdp(true)`, as in 2.x.

2.x:

```java
CreateOrUpdateResult<UserRead> result =
        permit.api.users.sync(new UserCreate("john").withEmail("john@example.com"));
if (result.wasCreated()) permit.api.users.assignRole("john", "viewer", "acme");
for (RoleAssignmentRead assignment : permit.api.users.getAssignedRoles("john", "acme", 1, 100)) {
    roles.add(assignment.role);
}
```

3.0:

```java
UserSyncResult result =
        permit.users().sync(UserCreate.builder("john").email("john@example.com").build());
if (result.created()) {
    permit.users()
            .assignRole("john", UserRoleCreate.builder("viewer").tenant("acme").build());
}
for (RoleAssignmentRead assignment : permit.users().getAssignedRoles("john", "acme")) {
    roles.add(assignment.role());
}
```

A filter is a list, so one call can ask for several users, roles or tenants:

3.0:

```java
RoleAssignmentListOptions admins =
        RoleAssignmentListOptions.builder()
                .tenants(List.of("acme"))
                .roles(List.of("admin"))
                .build();
for (RoleAssignmentRead assignment : permit.roleAssignments().all(admins)) {
    users.add(assignment.user());
}
```

#### JAVA-3-19 · Data that 2.x leaves out

The API sends these values, and 2.x drops them without an error. The models of 3.0 have them, so you
can remove code that reads them in another way.

| Model | Values |
| --- | --- |
| `ConditionSetRead` | `renderIssue()` |
| `EnvironmentRead` | `emailConfiguration()`, `jwks()`, `jwksUnpinned()` and `settings()` |
| `ProjectRead` | The content of `settings()` |
| `ResourceAttributeRead` | `builtIn()` |
| `ResourceRead` | `actionGroups()` and `typeAttributes()` |
| `UserRead` | `createdAt()`, `updatedAt()`, and `resourceInstanceRoles()` of each of the `associatedTenants()` |

`allDetailed` and `listDetailed` are new. For relationship tuples they also return the details of the
subject, the relation, the object and the tenant, and for resource instances the relationships.

### Verify the upgrade

Run the tests of the application. Test a user who is allowed, a user who is denied, and a PDP that
cannot be reached. The last one must not give access. Search the code for `catch (IOException`,
`(Double)` and `io.permit.sdk`.

## From 1.x to 2.x

### JAVA-2-01 · Handle permission check errors

Version 2.0 added the checked exception `io.permit.sdk.api.PermitApiError` to `check`,
`checkUrl`, `bulkCheck`, `checkInAllTenants` and `getUserPermissions`. Update wrappers to
declare or catch the exception in addition to `IOException`.

A completed check can return `false` for a denied request. A failed request can throw.
Keep the operation protected in either case. Log only sanitized diagnostic information.

### JAVA-2-02 · Add the Permit repository

Version 2.3.0 and later are published to `https://maven.permit.io` instead of Maven Central.
Add that repository to the build as shown in the [install instructions](README.md#install)
before changing the version. Keep Maven Central for the dependencies of the SDK. If builds
use a repository proxy, ask its administrator to add `https://maven.permit.io` as a remote.

## From 0.x to 1.x

### JAVA-1-01 · Update 0.x management API calls

Version 1.0 grouped operations under clients such as `permit.api.users` and
`permit.api.roles`. The generated request and response models use the
`io.permit.sdk.openapi.models` package.

| Earlier usage               | Replacement                               |
| --------------------------- | ----------------------------------------- |
| `permit.api.getUser(key)`   | `permit.api.users.get(key)`               |
| `permit.api.syncUser(user)` | `permit.api.users.sync(user).getResult()` |

When the caller distinguishes creation from update, retain the `CreateOrUpdateResult`
and call `wasCreated()`. Handle `PermitApiError` and `PermitContextError` in management API
calls alongside I/O errors. Verify that the key has the context the operation requires.

[skill]: .agents/skills/permit-java-migrate/SKILL.md
