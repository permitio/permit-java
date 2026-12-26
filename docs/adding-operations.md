# Add an API operation

A public method sends each operation in `api-specs/specs/operations.json`. This page shows how to
write one. `ServiceGuideTest` holds the same code, so it compiles and passes.

## The service

The registry gives the names: `service` is the accessor on `Permit`, and `method` is the method. The
service is a public final class in `io.permit.client`, with a constructor that is not public.

```java
public final class UsersService {
    private static final Route LIST =
            new Route("list_users", "GET", "/v2/facts/{proj_id}/{env_id}/users");
    private static final Route GET =
            new Route("get_user", "GET", "/v2/facts/{proj_id}/{env_id}/users/{user_id}");
    private static final Route CREATE =
            new Route("create_user", "POST", "/v2/facts/{proj_id}/{env_id}/users");

    private final Caller api;

    UsersService(Caller api) {
        this.api = api;
    }

    public Page<UserRead> list(ListOptions options) {
        return api.list(Call.inScope(LIST), options, ModelAccess.codecs().decodeUserRead());
    }

    public Page<UserRead> list() {
        return list(ListOptions.DEFAULT);
    }

    public Paged<UserRead> all(ListOptions options) {
        return api.all(
                Call.inScope(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeUserRead());
    }

    public Paged<UserRead> all() {
        return all(ListOptions.DEFAULT);
    }

    public UserRead get(String user) {
        return api.call(Call.inScope(GET, user), ModelAccess.codecs().decodeUserRead());
    }

    public UserRead create(UserCreate user) {
        String body = JsonOutput.write(user, ModelAccess.codecs().encodeUserCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeUserRead());
    }
}
```

Add the accessor to `Permit`, next to the others:

```java
public UsersService users() {
    return new UsersService(api);
}
```

## Rules

- **Route.** Copy the operation ID, method and path from the registry. If the ID is made from the
  path, such as `is_allowed_allowed_post`, or ends in `_handler`, write a short name in its place,
  such as `check`, and add it to `OperationNamesTest`. Errors and the log show the name. Never put a
  key into a path yourself. `Call.inScope` fills `{proj_id}` and `{env_id}`, and takes the other keys
  in order. `Call.of` is for a route whose keys all come from the caller.
- **Body.** The method takes the model of the request body. If the body has a single field and that
  field is a list, the method takes the list, such as `assignPermissions(role, List<String>)`, and
  builds the model itself. Do not offer both forms.
- **Reply.** `api.call` reads a value. `api.run` ignores the body, for a delete.
- **Query.** Use `call.withQuery(new Query().add(name, value))`. A null value is left out.
- **Lists.** Offer `list`, which returns one `Page`, and `all`, which returns a `Paged`. Both take
  `ListOptions`. A list with filters has its own options class, which adds the filters to the query
  and holds a `ListOptions` for the page. A filter refuses a blank text with `Arguments.notBlank` or
  `Arguments.texts`, which `BlankFilterTest` checks. Offer both without options too, unless the API
  needs a filter. `ListsWithoutOptionsTest` checks this. Look up the largest `per_page` in the spec, and
  pass it to `api.all` if it is not `Caller.MAX_PER_PAGE`. A `Paged` ends at the first empty page
  and never reads the counts. `list_operation_approvals` can give an empty page before the end, so do
  not offer `all` for it as it is. `list_role_assignments_detailed` can too, but only if the user or
  the role of every assignment on a page is gone, so the Javadoc of `allDetailed` says it.
- **PDP.** `permit.pdp()` sends to the PDP. The scope does not apply there. Add `.onlyInContainer()`
  to a route that the cloud PDP does not serve, so that its error says so.
- **Errors.** Throw nothing yourself. `Caller` turns each failure into a public exception, and a bad
  key into an `IllegalArgumentException` before it sends the operation.
- **Credentials.** If a call sends one, no exception, log or `toString()` may show it, even if the
  server sends it back. Use `call.withBearer("token", token)` for a token that replaces the API key,
  and `call.withSecrets(List.of(...))` for credentials in the body, a header or the query. For a user
  name and password, also give the password by itself. Use `call.withPossibleSecrets(...)` for values
  that are mostly ordinary text, such as the headers that a mapping rule matches: it leaves values
  shorter than 8 characters, because removing a `1` would garble the error. Test it with an error reply
  that repeats the credential.
- **Javadoc.** Describe the method, its parameters and the exceptions a caller can act on. A public
  signature cannot name a type of `io.permit.client.internal`.

## Facts

The services for users, tenants, role assignments, resource instances and relationship tuples send
their `/v2/facts` calls with `Facts` in place of `Caller`. `Facts` has the same methods. If the
client was built with `factsViaPdp(true)`, it sends each call to `/facts` on the PDP container, where
the scope does not apply. On a client from `withScope` it then throws `IllegalStateException`,
because the PDP would act on another environment. Write the route and the call as for the API:

```java
public UsersService users() {
    return new UsersService(facts);
}
```

Everything else goes to the API in both cases, also a `/v2/facts` route of another service, such as
those of condition set rules and user invites.

These five services also offer a wait. It returns a copy, and the original does not change:

```java
public UsersService waitForSync(Duration timeout) {
    return new UsersService(facts.waitForSync(new SyncWait(timeout, null)));
}

public UsersService waitForSync(Duration timeout, SyncPolicy policy) {
    return new UsersService(facts.waitForSync(new SyncWait(timeout, policy)));
}
```

- The PDP container waits for 11 writes only, which `Facts.WAITING` lists by name. Say in the
  Javadoc of each of them that it can wait. Any other call on a waiting copy throws
  `IllegalStateException`, so say in the Javadoc of `waitForSync` which methods it is for.
- The wait is added to the timeout of the call. Do not add it yourself.
- In the test, record one call through the PDP. If it can wait, record the header too.
- When a public method sends one of the 11, also set the PDP's own row, such as `POST /facts/users`,
  to `covered` in `operations.json`.

## When to send again

A `Route` without a `Resend` follows its method, which is right for most operations:

| Rule | Sent again after | Default for |
| --- | --- | --- |
| `IF_FAILED` | 429, 500, 502, 503, 504, a lost connection | GET, PUT, DELETE |
| `IF_REFUSED` | 429 | POST, PATCH |
| `IF_FAILED_OR_CONFLICT` | The same as `IF_FAILED`, and 409 | |
| `NEVER` | | |

After a failure other than 429, `IF_FAILED` also repeats a 409, because the server can still be at
work on the first request.

Name a rule only for an exception, as the last argument of `Route`. A POST can use `IF_FAILED` if it
only reads, or if the server answers the same request a second time with a success and changes
nothing more, such as a role assignment. This must also hold while the first request still runs, so
look for a unique constraint in the database. An operation that does something new each time, such
as rotating an API key, needs `NEVER`. A PUT or DELETE needs `IF_REFUSED` if the server refuses a
second request after the first one worked, such as approving an access request, which works only
while it is pending. If you are not sure that the server accepts the same request twice, use
`IF_REFUSED`.

A DELETE that answers 404 the second time keeps the default. Without a body, its path names the
object. A 404 is then a success if an earlier attempt of the call may have deleted the object, so
the method returns nothing. The 404 must have the error code `NOT_FOUND`, because a gateway can
answer 404 too. With a body, a 404 always throws. A 404 to the first attempt, or after only 429s,
also throws, so a mistyped key looks like a delete that worked only after an unclear failure. Add
the method to `DeletesTest`.

## The test

Each operation has a test that records the request. `StubServer` answers on a local port. Check the
request line, the body and the value that the method returns, with a key that needs encoding:

```java
server.then(reply(200, USER));
UserRead user = users.get("a b");
assertEquals("alice", user.key());
assertEquals("GET /v2/facts/p/e/users/a%20b HTTP/1.1", server.requests().get(0).line());
```

`PagedTest`, `CallerTest` and `HttpTransportTest` already cover paging, errors, timeouts and
retries. Test them again only for a route with its own rule.

## Before you commit

1. Set the operation's `status` to `covered` in `operations.json`.
2. Call the method in a [live scenario](../CONTRIBUTING.md#add-a-scenario), or list it in
   `local-only.txt` if CI cannot call it.
3. For a new service, add an [example](../CONTRIBUTING.md#examples-in-the-docs).
4. Run `./gradlew updateApiSnapshot` and review the change.
5. Run `./gradlew format`, and `./gradlew :test --tests 'io.permit.client.UsersServiceTest'` with the
   name of your test.
