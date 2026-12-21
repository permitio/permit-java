# Permit.io Java SDK

Use the Java SDK to check whether a user can perform an action on a resource. The client
asks your Permit policy decision point (PDP) for each authorization decision. It can also
sync users, assign roles and manage resources through the Permit API.

[Maven Central][central] · [Examples](#run-the-examples) · [Javadoc][javadoc] ·
[Changelog](CHANGELOG.md) · [Upgrading](MIGRATION.md)

## Install

The examples use the published `io.permit:permit-sdk-java:2.2.5` artifact. Choose the
dependency declaration for your build tool. Use Maven Central as your repository.

### Maven

Add this dependency to `pom.xml`.

```xml
<dependency>
  <groupId>io.permit</groupId>
  <artifactId>permit-sdk-java</artifactId>
  <version>2.2.5</version>
</dependency>
```

### Gradle

In `build.gradle` with the Groovy DSL, use

```groovy
dependencies {
    implementation 'io.permit:permit-sdk-java:2.2.5'
}
```

In `build.gradle.kts` with the Kotlin DSL, use

```kotlin
dependencies {
    implementation("io.permit:permit-sdk-java:2.2.5")
}
```

## Check a permission

Suppose Alice wants to read a report. Create a `document` resource with a `read` action in
your [Permit dashboard][dashboard]. Give a role that permission, then assign the role to
a test user with key `alice` in the `default` tenant.

Run a PDP for that environment and supply the environment API key through your server's
secret manager. The example reads `PERMIT_API_KEY` and uses `PDP_URL` when present.
Use a trusted HTTPS URL for a remote PDP. The local default is `http://localhost:7766`.

Save this example as `DocumentAccess.java` in your application and run its `main` method.

```java
import io.permit.sdk.Permit;
import io.permit.sdk.PermitConfig;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;
import java.io.IOException;

public final class DocumentAccess {
    public static void main(String[] args) throws IOException, PermitApiError {
        String key = System.getenv("PERMIT_API_KEY");
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Set PERMIT_API_KEY before running the example");
        }

        String pdp = System.getenv().getOrDefault("PDP_URL", "http://localhost:7766");
        Permit permit = new Permit(new PermitConfig.Builder(key).withPdpAddress(pdp).build());
        boolean allowed = permit.check(
            User.fromString("alice"), "read", Resource.fromString("document")
        );
        System.out.println(allowed ? "Allowed" : "Denied");
    }
}
```

Expect `Allowed` after the PDP syncs. Remove the test role and repeat the check. Expect
`Denied` unless another rule grants access. In an application, reuse the client and derive
the user key from the authenticated session. Only return protected data when the check
returns `true`. If a request fails, keep the data protected while handling the exception.

### Specify a tenant and attributes

Use the builders to pass a resource key, tenant and attributes. This checks a single
document in the `engineering` tenant. The department should come from trusted application
data. Passing an attribute to a check does not update the user's stored record.

```java
java.util.HashMap<String, Object> attributes = new java.util.HashMap<>();
attributes.put("department", "engineering");
User alice = new User.Builder("alice").withAttributes(attributes).build();
Resource report = new Resource.Builder("document")
    .withKey("report-7")
    .withTenant("engineering")
    .build();
boolean canReadReport = permit.check(alice, "read", report);
```

### Sync a user

After authentication, use the same stable user key for synchronization and permission
checks. This call **creates or updates the user** in the configured Permit environment.

```java
User account = new User.Builder("alice").withEmail("alice@example.com").build();
boolean created = permit.api.users.sync(account).wasCreated();
```

A successful update returns `false` from `wasCreated()`. Handle `PermitContextError` as well as
`IOException` and `PermitApiError` when syncing. The [user sync example][sync] shows how to
use the result. Synchronization and role assignment are separate operations.

## Run the examples

From a source checkout, use JDK 25 and the included Gradle wrapper. The examples read
`PERMIT_API_KEY` and accept an optional `PDP_URL`. Use a disposable environment for writes.

| Example                                           | Command                             |
| ------------------------------------------------- | ----------------------------------- |
| [Check a permission in the default tenant][basic] | `./gradlew basicPermissionCheck`    |
| [Use attributes and a tenant][advanced]           | `./gradlew advancedPermissionCheck` |
| [Create or update a test user][sync]              | `./gradlew syncUser`                |

The SDK and examples target Java 8 bytecode. Building from source uses a newer JDK for
the test and formatting tools.

## Test and browse the API

The default tests use local fixtures. They require no API key or running PDP.

```sh
./gradlew test
./gradlew test --tests 'io.permit.sdk.examples.*'
./gradlew javadoc
```

Open `build/docs/javadoc/index.html` for the current checkout. For version 2.2.5,
start with [Permit][permit] for authorization methods and [PermitConfig][config] for
client settings. See the [complete Javadoc][javadoc] for additional APIs.

For setup, formatting and OpenAPI generation, see [Contributing](CONTRIBUTING.md).
Read the [Permit documentation][docs], [report a bug][issues] or
[report a security issue privately](SECURITY.md). Licensed under [Apache 2.0](LICENSE).

[central]: https://central.sonatype.com/artifact/io.permit/permit-sdk-java/2.2.5
[dashboard]: https://app.permit.io/
[docs]: https://docs.permit.io/
[issues]: https://github.com/permitio/permit-java/issues
[javadoc]: https://javadoc.io/doc/io.permit/permit-sdk-java/2.2.5/index.html
[permit]: https://javadoc.io/doc/io.permit/permit-sdk-java/2.2.5/io/permit/sdk/Permit.html
[config]: https://javadoc.io/doc/io.permit/permit-sdk-java/2.2.5/io/permit/sdk/PermitConfig.html
[basic]: examples/src/main/java/io/permit/sdk/examples/BasicPermissionCheckExample.java
[advanced]: examples/src/main/java/io/permit/sdk/examples/AdvancedPermissionCheckExample.java
[sync]: examples/src/main/java/io/permit/sdk/examples/UserSyncExample.java
