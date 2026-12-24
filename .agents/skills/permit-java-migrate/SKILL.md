---
name: permit-java-migrate
description: Upgrade a consuming Java application to a newer major version of the Permit Java SDK, such as 2.x to 3.0.
---

# Upgrade a Permit Java consumer

Read the [migration guide][guide]. Apply the entries that concern the application, and report the
results with their IDs.

## Every upgrade

1. Find the declaration of the SDK version and run the application's tests before you change
   anything. Keep the build tool and the way it manages dependencies. Do not downgrade.
2. Change the code as described below for the versions that you cross, oldest first.
3. Build the application and run its tests with fake responses. Review the dependency and lockfile
   changes. Never use live Permit credentials or write to a real environment.
4. Report each ID that you applied, each place that needs a decision of the owner, and what you did
   not test.

## From 2.x to 3.0

1. Move to 2.3.0 first. Fix the deprecation warnings that name a replacement in 2.x, and leave those
   whose replacement is in 3.0. Check that the build uses Java 17 or later.
2. Still on 2.x, make sure that a test covers each call to the SDK: the request path and body, the
   result, and what happens if the call fails. Add those that are missing. A test that checks only
   that a call was made does not find a wrong value.
3. JAVA-3-07 concerns every application. Look at the time limits, and at code that keeps the answer of
   a failed call.
4. Before you change the dependency, search for the changes that the compiler does not find:

   | Search for | Entry |
   | --- | --- |
   | `catch` and `throws` with `IOException` or `Exception` around SDK calls | JAVA-3-01 |
   | `@Transactional` methods that call the SDK | JAVA-3-01 |
   | `.list(`, `listTenantUsers(` and `getAssignedRoles(` without a page size | JAVA-3-02 |
   | `(Double)`, `(double)` and `Map<String, Double>` on values from the SDK | JAVA-3-03 |
   | `.put`, `.add`, `.remove`, `.compute` and `.sort(` on a map or list from the SDK, also in `putIfAbsent(` and `putAll(` | JAVA-3-04 |
   | Attributes that hold null, a date, a set, an array or an object | JAVA-3-05, JAVA-3-06 |
   | `wasCreated(`, and code that handles status 404 after a delete | JAVA-3-07 |
   | `cancel(true)`, `shutdownNow(` and `interrupt(` on threads that call the SDK | JAVA-3-37 |
   | `PERMIT_API_KEY`, `PERMIT_API_URL` and `PERMIT_PDP_URL` in the deployment | JAVA-3-08 |
   | Stored or compared IDs of action groups | JAVA-3-09 |
   | OkHttp, SLF4J or Logback classes without their own dependency | JAVA-3-10 |
   | Dependencies, constraints and checksums in the build that only 2.x needs, such as Gson or Guava | JAVA-3-10 |
   | `new Permit(` that runs more than once, such as for each request or test | JAVA-3-13 |
   | Code that handles status 409 after assigning a role. Keep it if two calls for the same assignment can happen at the same moment | JAVA-3-31 |
   | `new Enforcer(` and `contextStore` | JAVA-3-20 |
   | `checkInAllTenants(` with a custom policy that reads `resource.context.tenant` | JAVA-3-33 |
   | Keys with a slash or another special character, and code that encodes keys, such as `URLEncoder` | JAVA-3-34 |
   | `withKey(` and `fromString(` with an ID that can be null or blank | JAVA-3-35 |
   | `checkInAllTenants(`, also its fake replies in tests | JAVA-3-36 |
   | Keys, actions, URLs and filter lists of a decision that can be blank or empty | JAVA-3-21 |
   | `withFactsSyncTimeout` without `withProxyFactsViaPdp(true)`, an empty API key, and PDP or API URLs with an underscore in the host | JAVA-3-21 |
   | Fake replies in tests that leave fields out, such as `{}` | JAVA-3-12 |
   | `fromValue(` of an enum | JAVA-3-17 |
   | `Resource.fromString(` and `Resource.Builder(` with a colon or a variable | JAVA-3-22 |
   | `withFirstName(` and `withLastName(` on the user of a decision | JAVA-3-23 |
   | A `User`, a `Resource` or a model in a text, or with `toString()`, also in tests | JAVA-3-24 |
   | A model from the SDK that a JSON library writes, or that a controller returns | JAVA-3-27 |
   | `.with...(` and constructors of models, and filters of lists, with a value that can be null or blank | JAVA-3-32 |
   | `withProxyFactsViaPdp(true)` together with `setContext(` or `LevelContext(` | JAVA-3-30 |

5. Change the dependency and the imports. Fix what the compiler reports with JAVA-3-11 to JAVA-3-18,
   JAVA-3-25, JAVA-3-28, JAVA-3-29 and JAVA-3-31. JAVA-3-15 lists the models with another name.
   `GroupRead` exists in both versions, but in 3.0 it has no users and roles.
6. Read JAVA-3-31 in full if the application lists role assignments or uses the result of a user sync.
   Some of its changes compile without an error.
7. Test a user who is allowed, a user who is denied, and a PDP that cannot be reached. The last one
   must not give access. Build the client of the tests with `retry(RetryPolicy.none())`, so that they
   do not wait for retries. If the application only manages users, roles or other data, test each call
   with a failure instead.

## Older versions

- JAVA-1-01: inspect management operations and model imports. Use the grouped API clients. Keep
  whether the caller needs a created flag, the returned user or both, and test create and update.
- JAVA-2-01: inspect the callers of the check methods, and propagate or handle the checked
  exceptions. Keep protected operations inaccessible on a denial or an error.
- JAVA-2-02: add the repository `https://maven.permit.io` to the build.

[guide]: https://github.com/permitio/permit-java/blob/master/MIGRATION.md
