---
name: permit-java-migrate
description: Upgrade a consuming Java application to the published Permit Java SDK 2.x API.
---

# Upgrade a Permit Java consumer

Read the [migration guide](../../../MIGRATION.md). Apply the relevant entries to the
requested consuming application and report results using the stable IDs.

1. Locate the SDK version declaration and run the consumer's baseline tests. Preserve
   the existing build tool and dependency management strategy. Change the existing pin
   to the requested published version. Do not downgrade applications.
2. For JAVA-1-01, inspect management operations and model imports. Update typed callers
   to use the grouped API clients. Preserve whether the caller needs a created flag,
   returned user or both. Cover both create and update behavior.
3. For JAVA-2-01, inspect callers of the affected check methods and propagate or handle
   checked exceptions. Keep protected operations inaccessible on denial or errors.
4. Build the consumer and run its tests with fake responses. Review dependency and lockfile
   changes. Report tests and any unresolved application-specific behavior. Never use
   live Permit credentials or write to a real environment when checking a migration.
