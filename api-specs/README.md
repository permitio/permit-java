# Pinned API specs

This project checks which operations of the Permit API and the PDP the SDK covers, and generates the
models of `io.permit.client.model`. It runs with `./gradlew check`, or alone with `./gradlew :api-specs:check`. It is not part of the SDK's jar.

| File in `specs/` | Contents |
| --- | --- |
| `control-plane.json`, `pdp-container.json`, `pdp-cloud.json` | Specs as published, in normal form. Do not edit them. |
| `sources.json` | Where each spec came from: URL or image, date, SHA-256 as fetched and as pinned, operations |
| `corrections.json` | Reviewed corrections, for where a spec is wrong |
| `operations.json` | The SDK's decision for each operation |
| `behaviour.json` | What the API and the PDP do where a spec does not say, with the evidence |
| `models.json` | The name of each model, and the fields that need a decision |

## Refresh a spec

```sh
./gradlew :api-specs:refreshSpec -Pspec=control-plane
./gradlew :api-specs:refreshSpec -Pspec=pdp-cloud
./gradlew :api-specs:refreshSpec -Pspec=pdp-container -PpdpImage=permitio/pdp-v2:TAG@sha256:DIGEST
./gradlew :api-specs:check
```

No refresh needs an API key. The container PDP publishes its spec only from its image, so that
refresh runs the image with Docker, without a network. Without `-PpdpImage` it uses the recorded
image.

Normal form sorts the keys and leaves out `example` and `examples`, because the API invents new IDs
for its examples each time a server starts. When nothing else changed, a refresh changes no file.

The check then lists each operation without a row, each stale row and each stale correction.

## See what changed

```sh
./gradlew :api-specs:compareLiveSpecs
```

This compares the two published specs with the pinned ones, and the pinned PDP image with the
tag `latest` on Docker Hub. It changes no file. It fails only if it could not compare one.

`spec-drift.yml` runs it each Monday and posts the result to Slack. The job summary names each
operation and schema that changed. After a change, refresh the spec in a pull request. The workflow
does not do it.

## Correct a spec

A correction has an `id`, the `spec`, a `ticket`, a `reason` and its `changes`. Each change has a
`path` (a JSON pointer) and:

- `expect` and `value` to replace a value
- `expect` alone to remove it
- `value` alone to add it

`expect` must equal what the spec holds, and an added path must not exist. So a correction fails once
upstream fixes the spec, and can then be removed. Corrections apply in memory, in the order listed.
The key `x-any-method` stands for a path that takes every HTTP method.

## Decide about an operation

`operations.json` has one row per operation on one line, under `api` or `pdp`, sorted by path.

| Key | Meaning |
| --- | --- |
| `route`, `id`, `stage`, `servedBy` | From the spec, and compared with it. `stage` is `ga`, `early-access` or `deprecated`. `servedBy` tells which PDP has a route: `container`, `cloud` or `container+cloud`. |
| `reply` | The form of a successful reply, compared with the spec: `none`, `one`, `list` or `page`. `none` also when only some successful replies have a body, and `page` when the API returns a list or a page. Left out where the spec does not say, and on an excluded row. |
| `requires` | The required parameters outside the path, compared with the spec, such as `header X-Request-ID`. For a route of both PDPs, those of either. Left out when there are none, and on an excluded row. An optional parameter is not recorded. |
| `status` | `planned`: the SDK is to send it. `covered`: a public method sends it, and a test records the request. `excluded`: the SDK does not send it. |
| `service`, `method` | The Java method. `users` and `list` mean `permit.users().list(...)`. The service `permit` means a method of the client itself. |
| `noMethod` | In place of `service` and `method`: why a targeted route has no method of its own |
| `change` | Compared with 2.x: `kept`, `added` or `dropped` |
| `reason` | For an excluded row, a key of `reasons` at the top of the file |
| `note` | What to know before implementing it |

Iterators such as `all`, and helpers such as `filterObjects`, reuse a listed operation and have no
row. A facts route of the PDP names the same method as its API route.

The SDK's `WireTestCoverageTest` fails when a `covered` row names no public method, and when a
public method that can send a request is not called by a test that uses the stub server.

## Record a behaviour

`behaviour.json` has three parts, one entry per line:

- `sources`: where the evidence comes from, with its `date` and `how`: `measured` against a running
  service, `reported` by another SDK, or `read` in the source code
- `facts`: a `finding` with its `sources`. `liveCheck` says what is still to be checked against the
  hosted service, and is required when no source is a measurement. `correction` names the correction
  that the fact led to.
- `nulls`: what `null` does to each nullable field of a request

| `null` | Meaning |
| --- | --- |
| `clears` | It removes the value, or turns a default off. Leaving the field out does not. |
| `ignored` | It has the effect of leaving the field out |
| `rejected` | The API answers 422, although the spec allows it |

A model gets a way to send `null` only for `clears`. The check fails when a nullable field of a
request has no row, so a refreshed spec asks for the decision.

## Generate the models

```sh
./gradlew :api-specs:generateModels
./gradlew updateApiSnapshot
```

The first command writes the models that the targeted operations use, and deletes those that they
stopped using. Commit the result. `./gradlew :api-specs:checkModels`, a part of `check`, fails when
the committed files differ.

`models.json` holds what must not change by itself:

- `models`: one row per schema, with its `class`. A renamed or new schema has no row, so the
  generator stops. If the API only renamed the schema, change `schema` and keep `class`. A class
  name writes an acronym as a word: `ApiKeyRead` for the schema `APIKeyRead`. `required`
  is the order in which the builder takes the required values. `as` replaces `class` for a schema
  without a class, as the first table says.
- `names`: the Java name of a field whose JSON name does not work in Java or Kotlin, or is not clear.
  `env_id` applies to every model, and `APIKeyRead.env` to one schema.
- `notes`: what the Javadoc says before the text of the spec, for a schema or a field of it
- `spelling`: spelling mistakes and internal names in the spec's descriptions, corrected in the
  Javadoc
- `notBlank`: the keys that a builder refuses if they are blank
- `fields`: one row per field that needs a decision, with `as`, and a `reason` where the second
  table says

| `as` of a model | Meaning |
| --- | --- |
| `page` | A page of a list. Only its items get a class. The generator stops when it has anything but the items and the counts. |
| `empty` | A result without fields |
| `list` | A request body with a single list. It gets an encoder that takes the list. |
| `client` | The client writes or reads it by hand. Needs a `reason`, and its `fields` with the form of each. |
| `same` | It shares the class of the schema in `of`. |
| `omitted` | A query parameter or a map key that the SDK does not offer. Needs a `reason`. |

The generator stops when a schema with `same` and the one in `of` differ in a field, its type, or
whether it is required. Descriptions can differ. `adds` lists the fields that only the schema with
`same` has. The class then has them as fields that can be null, and their Javadoc names the calls that
return them.

A public class can be removed only in a major version, so `ReachableModelsTest` fails for a model
that no public method takes or returns, directly or inside another model.

| `as` of a field | Meaning |
| --- | --- |
| `secret` | A credential. Its type is `Secret`, or `class`. It never shows in `toString()`. |
| `redacted` | It can hold a credential or personal data. The type stays, and `toString()` shows `[REDACTED]`. |
| `shown` | It looks like a credential or personal data, or can hold any content, and `toString()` can show it. Needs its `form` and a `reason`. |
| `omitted` | The model does not have the field. Needs a `reason`. |
| `object` | The model gives the value as a map. Needs a `reason`. |
| `enum` | The spec lists the values without a name. `class` names them. |

A `form` is a type or the name of a schema, `[string]` for a list, `{string}` for a map, `password`
for what the spec marks as one, `any`, or several with ` | ` between them, such as `string | null`.
The generator stops when a field has another form than its row says.

The generator stops at a field that has no row, if its name looks like a credential or like personal
data, such as the name, the email address or the phone number of a person, or if the spec marks it
as a password or as `writeOnly`. A boolean needs no row. The generator also stops at a type or a form
that it does not know, at a schema that is not an object with fixed fields, and at a request without
a field that the API requires.

A field that can hold any content needs a row too: any value, a map of texts, or texts in nested
lists and maps. `*.settings` stands for the field `settings` of every model, and can only be
`redacted`. To show such a field, give each model a row of its own. The row for every model does not
apply to a field of that name with a fixed form: `*.attributes` hides the attributes of a user, and
not the definitions of the attributes of a resource.

Personal data has a row for its name too: `*.email` hides the email address in every model. The names
of tenants, roles, resources and other things are not personal data, and neither are keys and IDs.
A field that differs gets a row of its own, such as `UserRead.email`, which comes first.

Rules that the models follow:

- A builder takes the required values, and a setter does not accept null. A field that `null` clears,
  as `behaviour.json` says, also has a `clear` method.
- A reply fails without a required field. A field that the spec calls optional can also be null.
  Where the spec gives a default, the accessor returns it.
- Enums keep values that this version does not know, and unknown fields are ignored.
- A model is early access when only early-access operations use it.
