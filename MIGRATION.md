# Upgrade the Java SDK

Find the current `io.permit:permit-sdk-java` version in your Maven POM, Gradle build or
version catalog. Review each major boundary below that applies to the application.
Update the existing dependency declaration to the [published version](README.md#install)
and review the resolved dependency changes.

## JAVA-1-01 · Update 0.x management API calls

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

## JAVA-2-01 · Handle permission check errors

Version 2.0 added the checked exception `io.permit.sdk.api.PermitApiError` to `check`,
`checkUrl`, `bulkCheck`, `checkInAllTenants` and `getUserPermissions`. Update wrappers to
declare or catch the exception in addition to `IOException`.

A completed check can return `false` for a denied request. A failed request can throw.
Keep the operation protected in either case. Log only sanitized diagnostic information.

## JAVA-2-02 · Add the Permit repository

**Version 2.3.0 is not released yet.** Until then, use 2.2.5 from Maven Central.

Version 2.3.0 and later are published to `https://maven.permit.io` instead of Maven Central.
Add that repository to the build as shown in the [install instructions](README.md#install)
before changing the version. Keep Maven Central for the dependencies of the SDK. If builds
use a repository proxy, ask its administrator to add `https://maven.permit.io` as a remote.

## Verify the upgrade

Build and run the consuming application's tests. Exercise a permitted identity, a denied
identity, an unexpected PDP response and an unavailable PDP. Cover each tenant used by
the application. For user synchronization, test both creation and update with local
fixtures. Compare the results against the [versioned Javadoc][javadoc].

[javadoc]: https://javadoc.io/doc/io.permit/permit-sdk-java/2.2.5/index.html
