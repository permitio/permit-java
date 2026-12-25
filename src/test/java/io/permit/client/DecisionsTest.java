package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.internal.json.JsonValues;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigInteger;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Checks each row of docs/decisions.md. */
@Timeout(60)
class DecisionsTest {
    private static final User USER = User.of("john");
    private static final Resource BUDGET = Resource.of("document", "budget");
    private static final CheckRequest CHECK = CheckRequest.of(USER, "read", BUDGET);
    private static final String URL = "https://app.example.com/a?b=c";
    private static final AuthZenEvaluation EVALUATED =
            AuthZenEvaluation.of(
                    AuthZenSubject.of("user", "john"),
                    "read",
                    AuthZenResource.of("document", "budget"));

    private static final String SENT_CHECK =
            """
            {"user":{"key":"john"},"action":"read",\
            "resource":{"type":"document","key":"budget","tenant":"default",\
            "context":{"tenant":"default"}}%s}\
            """;

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(StubServer.reply(200, "{\"allow\":false}"));
        permit = builder().build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private Permit.Builder builder() {
        return Permit.builder()
                .environment(name -> null)
                .apiKey("canary-canary-canary")
                .pdpUrl(server.url())
                .retry(RetryPolicy.of(2, Duration.ofMillis(1)));
    }

    /** Every call, with the shortest reply that it accepts. */
    enum Operation {
        CHECK_ONE("/allowed", "{\"allow\":true}", p -> p.check(USER, "read", BUDGET)),
        CHECK_URL("/allowed_url", "{\"allow\":true}", p -> p.checkUrl(USER, "GET", URL, "acme")),
        BULK("/allowed/bulk", "{\"allow\":[{\"allow\":true}]}", p -> p.bulkCheck(List.of(CHECK))),
        ALL_TENANTS(
                "/allowed/all-tenants",
                "{\"allowed_tenants\":[]}",
                p -> p.checkInAllTenants(USER, "read", BUDGET)),
        FILTER(
                "/allowed/bulk",
                "{\"allow\":[{\"allow\":true}]}",
                p -> p.filterObjects(USER, "read", List.of("budget"), key -> BUDGET)),
        USER_TENANTS("/user-tenants", "[]", p -> p.getUserTenants(USER)),
        USER_PERMISSIONS(
                "/user-permissions",
                "{}",
                p -> p.getUserPermissions(UserPermissionsQuery.of(USER))),
        AUTHORIZED_USERS(
                "/authorized_users",
                "{\"resource\":\"document:budget\",\"tenant\":\"default\",\"users\":{}}",
                p -> p.getAuthorizedUsers("read", BUDGET)),
        EVALUATION(
                "/access/v1/evaluation",
                "{\"decision\":true}",
                p -> p.authZen().evaluation(EVALUATED)),
        EVALUATIONS(
                "/access/v1/evaluations",
                "{\"evaluations\":[{\"decision\":true}]}",
                p -> p.authZen().evaluations(List.of(EVALUATED))),
        SEARCH_SUBJECTS(
                "/access/v1/search/subject",
                "{\"results\":[]}",
                p -> p.authZen().searchSubjects("user", "read", EVALUATED.resource())),
        SEARCH_RESOURCES(
                "/access/v1/search/resource",
                "{\"results\":[]}",
                p -> p.authZen().searchResources(EVALUATED.subject(), "read", "document")),
        SEARCH_ACTIONS(
                "/access/v1/search/action",
                "{\"results\":[]}",
                p -> p.authZen().searchActions(EVALUATED.subject(), EVALUATED.resource()));

        final String path;
        final String reply;
        final Function<Permit, Object> call;

        Operation(String path, String reply, Function<Permit, Object> call) {
            this.path = path;
            this.reply = reply;
            this.call = call;
        }
    }

    private void answer(String body) {
        server.then(StubServer.reply(200, body));
    }

    private void refused(Executable call) {
        UnexpectedResponseException e = assertThrows(UnexpectedResponseException.class, call);
        assertEquals(200, e.status());
    }

    private String sentBody() {
        assertEquals(1, server.requests().size());
        return server.requests().get(0).body();
    }

    // Replies to a check

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "{\"allow\":true} | true",
                "{\"allow\":false} | false",
                "{\"allow\":true,\"result\":false,\"debug\":{\"a\":[]}} | true",
                "{\"allow\":false,\"result\":true,\"query\":{\"allow\":true}} | false",
                "{\"result\":true,\"allow\":false} | false",
                "{\"allow\":true,\"debug\":null} | true",
                "{\"score\":1.5E3,\"allow\":true,\"n\":-2E-1} | true",
            })
    void readsDecisionOnlyFromAllow(String body, boolean allowed) {
        answer(body);
        answer(body);
        assertEquals(allowed, permit.check(USER, "read", BUDGET));
        assertEquals(allowed, permit.checkUrl(USER, "GET", URL, "acme"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"allow\":null}",
                "{\"allow\":\"true\"}",
                "{\"allow\":\"false\"}",
                "{\"allow\":1}",
                "{\"allow\":0}",
                "{\"allow\":{\"allow\":true}}",
                "{\"allow\":[true]}",
                "{\"result\":true}",
                "{\"result\":{\"allow\":true}}",
                "{\"Allow\":true}",
                "{\"ALLOW\":false}",
                "{\"allow \":true}",
                "{\"allow\":false,\"allow\":true}",
                "{\"allow\":true,\"allow\":true}",
                "{\"allow\":TRUE}",
                "{\"allow\":truE}",
                "{\"allow\":true,\"text\":\"\\u12G4\"}",
                "{\"allow\":true,\"text\":\"\\x\"}",
                "{\"allow\":yes}",
                "{\"allowed\":true}",
                "{\"allow\":false,\"\\u0061llow\":true}",
                "{\"allow\"=true}",
                "{\"allow\":true,}",
                "{,\"allow\":true}",
                "{\"allow\":true;\"a\":1}",
                "{\"allow\":true \"a\":1}",
                "{\"allow\":truefalse}",
                "{\"debug\":{\"a\":1,},\"allow\":true}",
                "{'allow':true}",
                "{allow:true}",
                "[{\"allow\":true}]",
                "true",
                "false",
                "\"true\"",
            })
    void refusesReplyThatIsNoDecision(String body) {
        answer(body);
        refused(() -> permit.check(USER, "read", BUDGET));
        answer(body);
        refused(() -> permit.checkUrl(USER, "GET", URL, "acme"));
        answer("{\"allow\":[" + body + "]}");
        refused(() -> permit.bulkCheck(List.of(CHECK)));
    }

    // Replies to a bulk check

    @Test
    void returnsBulkDecisionsInOrder() {
        answer(
                "{\"allow\":[{\"allow\":true,\"result\":false},{\"allow\":false},{\"allow\":true}]}");
        assertEquals(List.of(true, false, true), permit.bulkCheck(List.of(CHECK, CHECK, CHECK)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"allow\":[]}",
                "{\"allow\":[{\"allow\":true}]}",
                "{\"allow\":[{\"allow\":true},{\"allow\":true},{\"allow\":true}]}",
                "{\"allow\":[{\"allow\":true},null]}",
                "{\"allow\":[{\"allow\":true},{}]}",
                "{\"allow\":[true,true]}",
                "{\"allow\":[{\"allow\":true},{\"allow\":true},]}",
                "{\"allow\":[{\"allow\":true},,{\"allow\":true}]}",
                "{\"allow\":true}",
                "{\"allow\":null}",
                "{\"allow\":{\"0\":{\"allow\":true},\"1\":{\"allow\":true}}}",
                "{\"result\":[{\"allow\":true},{\"allow\":true}]}",
                "[{\"allow\":true},{\"allow\":true}]",
                "{}",
            })
    void refusesBulkReplyThatDoesNotMatchTheChecks(String body) {
        answer(body);
        refused(() -> permit.bulkCheck(List.of(CHECK, CHECK)));
    }

    @Test
    void saysWhatToCheckAfterABulkReplyWithAnotherNumberOfDecisions() {
        String check = "If you run the PDP yourself, check its version and its logs";
        answer("{\"allow\":[]}");
        String none =
                assertThrows(
                                UnexpectedResponseException.class,
                                () -> permit.bulkCheck(List.of(CHECK, CHECK)))
                        .getMessage();
        assertTrue(
                none.endsWith(
                        "the reply has 0 decisions for 2 checks. "
                                + check
                                + ". A container older than 0.9.0 gives none until its policy is"
                                + " loaded"),
                none);
        answer("{\"allow\":[{\"allow\":true}]}");
        String fewer =
                assertThrows(
                                UnexpectedResponseException.class,
                                () -> permit.bulkCheck(List.of(CHECK, CHECK)))
                        .getMessage();
        assertTrue(fewer.endsWith("the reply has 1 decisions for 2 checks. " + check), fewer);
    }

    @Test
    void sendsNothingForNoChecks() {
        assertEquals(List.of(), permit.bulkCheck(List.of()));
        assertEquals(0, server.requests().size());
    }

    @Test
    void refusesEmptyBulkCheckOnClosedClient() {
        permit.close();
        assertThrows(IllegalStateException.class, () -> permit.bulkCheck(List.of()));
    }

    @Test
    void filtersObjectsInOrder() {
        String first = new String("a");
        String same = new String("a");
        answer("{\"allow\":[{\"allow\":true},{\"allow\":false},{\"allow\":true}]}");
        List<String> allowed =
                permit.filterObjects(
                        USER,
                        "read",
                        List.of(first, "b", same),
                        key -> Resource.of("document", key),
                        Map.of("ip", "10.0.0.1"));
        assertEquals(2, allowed.size());
        assertSame(first, allowed.get(0));
        assertSame(same, allowed.get(1));
        for (int i = 0; i < 3; i++) {
            assertEquals(Map.of("ip", "10.0.0.1"), Bodies.contextOf(sentBody(), i));
        }
        assertTrue(sentBody().contains("\"key\":\"b\""));
    }

    @Test
    void filtersNothingWithoutObjects() {
        assertEquals(
                List.of(), permit.filterObjects(USER, "read", List.<String>of(), key -> BUDGET));
        assertEquals(0, server.requests().size());
    }

    @Test
    void checksTheArgumentsOfAFilterWithoutObjects() {
        List<String> none = List.of();
        assertThrows(
                IllegalArgumentException.class,
                () -> permit.filterObjects(USER, " ", none, key -> BUDGET));
        assertThrows(
                NullPointerException.class,
                () -> permit.filterObjects(null, "read", none, key -> BUDGET));
    }

    // Replies with tenants

    @Test
    void keepsOnlyTenantsThatAllow() {
        answer(
                """
                {"allowed_tenants":[
                  {"allow":true,"tenant":{"key":"b","attributes":{"tier":1}},"result":false},
                  {"allow":false,"tenant":{"key":"denied","attributes":{}},"result":true},
                  {"allow":true,"tenant":{"key":"a","attributes":null}}]}\
                """);
        List<TenantDetails> tenants = permit.checkInAllTenants(USER, "read", BUDGET);
        assertEquals(List.of("b", "a"), tenants.stream().map(TenantDetails::key).toList());
        assertEquals(Map.of("tier", 1L), tenants.get(0).attributes());
        assertEquals(Map.of(), tenants.get(1).attributes());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "[]",
                "{\"allowed_tenants\":null}",
                "{\"allowed_tenants\":{}}",
                "{\"allow\":true}",
                "{\"allowed_tenants\":[null]}",
                "{\"allowed_tenants\":[{\"tenant\":{\"key\":\"a\"}}]}",
                "{\"allowed_tenants\":[{\"allow\":null,\"tenant\":{\"key\":\"a\"}}]}",
                "{\"allowed_tenants\":[{\"allow\":\"true\",\"tenant\":{\"key\":\"a\"}}]}",
                "{\"allowed_tenants\":[{\"allow\":true}]}",
                "{\"allowed_tenants\":[{\"allow\":true,\"tenant\":null}]}",
                "{\"allowed_tenants\":[{\"allow\":true,\"tenant\":\"a\"}]}",
                "{\"allowed_tenants\":[{\"allow\":true,\"tenant\":{}}]}",
                "{\"allowed_tenants\":[{\"allow\":false}]}",
                "{\"allowed_tenants\":[{\"allow\":false,\"tenant\":{}}]}",
                "{\"allowed_tenants\":[{\"key\":\"a\"}]}",
            })
    void refusesOtherRepliesForAllTenants(String body) {
        answer(body);
        refused(() -> permit.checkInAllTenants(USER, "read", BUDGET));
    }

    @Test
    void returnsUserTenantsInOrder() {
        answer("[{\"key\":\"b\",\"attributes\":{\"n\":null}},{\"key\":\"a\"}]");
        List<TenantDetails> tenants = permit.getUserTenants(USER);
        assertEquals(List.of("b", "a"), tenants.stream().map(TenantDetails::key).toList());
        assertTrue(tenants.get(0).attributes().containsKey("n"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"tenants\":[]}",
                "[null]",
                "[\"a\"]",
                "[{}]",
                "[{\"key\":1}]",
                "[{\"key\":null,\"attributes\":{}}]",
                "[{\"key\":\"a\",\"key\":\"b\"}]",
                "[{\"key\":\"a\",\"attributes\":[]}]",
            })
    void refusesOtherRepliesForUserTenants(String body) {
        answer(body);
        refused(() -> permit.getUserTenants(USER));
    }

    // Replies with permissions

    @Test
    void returnsPermissionsByObject() {
        answer(
                """
                {"__tenant:default":{"tenant":{"key":"default","attributes":{}},
                   "permissions":["document:read"],"roles":["viewer"]},
                 "document:budget":{"tenant":{"key":"default","attributes":{}},
                   "resource":{"type":"document","key":"budget","attributes":{"x":1}},
                   "permissions":[]}}\
                """);
        Map<String, ObjectPermissions> all =
                permit.getUserPermissions(UserPermissionsQuery.of(USER));
        assertEquals(List.of("__tenant:default", "document:budget"), List.copyOf(all.keySet()));
        ObjectPermissions inTenant = all.get("__tenant:default");
        assertEquals("default", inTenant.tenant().key());
        assertNull(inTenant.resource());
        assertEquals(List.of("document:read"), inTenant.permissions());
        assertEquals(List.of("viewer"), inTenant.roles());
        ObjectPermissions onObject = all.get("document:budget");
        assertEquals("document", onObject.resource().type());
        assertEquals("budget", onObject.resource().key());
        assertEquals(Map.of("x", 1L), onObject.resource().attributes());
        assertEquals(List.of(), onObject.permissions());
        assertEquals(List.of(), onObject.roles());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[]",
                "{\"a\":null}",
                "{\"a\":[]}",
                "{\"a\":{}}",
                "{\"a\":{\"permissions\":null}}",
                "{\"a\":{\"permissions\":\"document:read\"}}",
                "{\"a\":{\"permissions\":[1]}}",
                "{\"a\":{\"permissions\":[null]}}",
                "{\"a\":{\"permissions\":[]},\"a\":{\"permissions\":[\"document:read\"]}}",
                "{\"a\":{\"permissions\":[],\"tenant\":{}}}",
                "{\"a\":{\"permissions\":[],\"resource\":{\"key\":\"a\"}}}",
                "{\"permissions\":{\"a\":{\"permissions\":[]}}}",
            })
    void refusesOtherRepliesForPermissions(String body) {
        answer(body);
        refused(() -> permit.getUserPermissions(UserPermissionsQuery.of(USER)));
    }

    // Replies with users

    @Test
    void returnsAuthorizedUsers() {
        answer(
                """
                {"resource":"document:budget","tenant":"acme","users":{
                  "john":[
                    {"user":"john","tenant":"acme","resource":"__tenant:acme","role":"editor"},
                    {"user":"john","tenant":"acme","resource":"document:budget",
                     "role":"document#viewer","new":1}],
                  "nobody":[]}}\
                """);
        AuthorizedUsers found = permit.getAuthorizedUsers("read", BUDGET.inTenant("acme"));
        assertEquals("document:budget", found.resource());
        assertEquals("acme", found.tenant());
        assertEquals(List.of("john"), List.copyOf(found.users().keySet()));
        AuthorizedUserAssignment onObject = found.users().get("john").get(1);
        assertEquals("john", onObject.user());
        assertEquals("acme", onObject.tenant());
        assertEquals("document:budget", onObject.resource());
        assertEquals("document#viewer", onObject.role());
        assertThrows(UnsupportedOperationException.class, () -> found.users().clear());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "null",
                "[]",
                "{\"john\":null}",
                "{\"john\":{}}",
                "{\"john\":[null]}",
                "{\"john\":[{}]}",
                "{\"john\":[{\"tenant\":\"t\",\"resource\":\"a:b\",\"role\":\"r\"}]}",
                "{\"john\":[{\"user\":\"john\",\"resource\":\"a:b\",\"role\":\"r\"}]}",
                "{\"john\":[{\"user\":\"john\",\"tenant\":\"t\",\"role\":\"r\"}]}",
                "{\"john\":[{\"user\":\"john\",\"tenant\":\"t\",\"resource\":\"a:b\"}]}",
                "{\"john\":[],\"john\":[]}",
            })
    void refusesOtherRepliesForAuthorizedUsers(String users) {
        answer("{\"resource\":\"document:budget\",\"tenant\":\"t\",\"users\":" + users + "}");
        refused(() -> permit.getAuthorizedUsers("read", BUDGET));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"resource\":\"a:b\",\"tenant\":\"t\"}",
                "{\"resource\":\"a:b\",\"users\":{}}",
                "{\"tenant\":\"t\",\"users\":{}}",
            })
    void refusesAuthorizedUsersWithoutAField(String body) {
        answer(body);
        refused(() -> permit.getAuthorizedUsers("read", BUDGET));
    }

    @Test
    void asksForAuthorizedUsersInTheDefaultTenant() {
        answer(Operation.AUTHORIZED_USERS.reply);
        permit.getAuthorizedUsers("read", BUDGET, Map.of("ip", "10.0.0.1"));
        assertEquals(
                """
                {"action":"read","resource":{"type":"document","key":"budget",\
                "tenant":"default","context":{"tenant":"default"}},\
                "context":{"ip":"10.0.0.1"}}\
                """,
                sentBody());
        assertThrows(IllegalArgumentException.class, () -> permit.getAuthorizedUsers(" ", BUDGET));
    }

    // Every call

    @ParameterizedTest
    @EnumSource
    void usesItsRouteAndAcceptsItsReply(Operation operation) {
        answer(operation.reply);
        operation.call.apply(permit);
        assertEquals("POST " + operation.path + " HTTP/1.1", server.requests().get(0).line());
    }

    @ParameterizedTest
    @EnumSource
    void refusesReplyThatIsNotTheWholeJson(Operation operation) {
        String cut = operation.reply.substring(0, operation.reply.length() - 1);
        for (String body :
                List.of(
                        "",
                        " ",
                        "null",
                        "true",
                        "\"true\"",
                        "<html></html>",
                        cut,
                        operation.reply + "x",
                        operation.reply + operation.reply,
                        "/* */" + operation.reply,
                        ")]}'\n" + operation.reply,
                        "[[" + operation.reply + "]]")) {
            answer(body);
            refused(() -> operation.call.apply(permit));
        }
    }

    @ParameterizedTest
    @EnumSource
    void throwsForEveryErrorStatusEvenIfTheBodyAllows(Operation operation) {
        Map<Integer, Class<? extends PermitException>> failures =
                Map.of(
                        400, PermitApiException.class,
                        401, UnauthorizedException.class,
                        403, ForbiddenException.class,
                        404, NotFoundException.class,
                        422, ValidationException.class,
                        302, PermitApiException.class,
                        505, ServerException.class);
        failures.forEach((status, type) -> {
            int before = server.requests().size();
            server.then(StubServer.reply(status, operation.reply));
            assertEquals(
                    type,
                    assertThrows(PermitException.class, () -> operation.call.apply(permit))
                            .getClass());
            assertEquals(before + 1, server.requests().size());
        });
    }

    @ParameterizedTest
    @EnumSource
    void doesNotFollowRedirects(Operation operation) throws IOException {
        try (StubServer other = new StubServer(StubServer.reply(200, operation.reply))) {
            for (int status : new int[] {301, 302, 303, 307, 308}) {
                server.then(StubServer.reply(status, operation.reply, "Location: " + other.url()));
                assertThrows(PermitApiException.class, () -> operation.call.apply(permit));
            }
            assertEquals(0, other.requests().size());
        }
    }

    @ParameterizedTest
    @EnumSource
    void refusesReplyThatStopsInTheBody(Operation operation) {
        server.then(StubServer.cut(), StubServer.cut(), StubServer.cut());
        assertThrows(PermitConnectionException.class, () -> operation.call.apply(permit));
    }

    @ParameterizedTest
    @EnumSource
    void sendsAgainAfterFailureThatMayPass(Operation operation) {
        server.then(
                StubServer.reply(503, operation.reply),
                StubServer.drop(),
                StubServer.reply(200, operation.reply));
        operation.call.apply(permit);
        assertEquals(3, server.requests().size());
        assertEquals(server.requests().get(0).body(), server.requests().get(2).body());
    }

    @ParameterizedTest
    @EnumSource
    void throwsWhenEveryAttemptFails(Operation operation) {
        for (int status : new int[] {429, 500, 502, 503, 504}) {
            server.then(
                    StubServer.reply(status, operation.reply),
                    StubServer.reply(status, operation.reply),
                    StubServer.reply(status, operation.reply));
            PermitApiException e =
                    assertThrows(PermitApiException.class, () -> operation.call.apply(permit));
            assertEquals(status, e.status());
        }
        server.then(StubServer.drop(), StubServer.drop(), StubServer.drop());
        assertThrows(PermitConnectionException.class, () -> operation.call.apply(permit));
    }

    @ParameterizedTest
    @EnumSource
    void saysThatOnlyTheContainerServesTheCall(Operation operation) {
        boolean containerOnly =
                operation == Operation.ALL_TENANTS || operation == Operation.CHECK_URL;
        for (int status : new int[] {404, 405, 501}) {
            server.then(StubServer.reply(status, ""));
            PermitApiException e =
                    assertThrows(PermitApiException.class, () -> operation.call.apply(permit));
            assertEquals(
                    containerOnly, e.getMessage().contains("Only the PDP container"), e.toString());
            assertEquals(
                    !containerOnly, e.getMessage().endsWith(": status " + status), e.toString());
            assertEquals(
                    operation == Operation.ALL_TENANTS,
                    e.getMessage().contains("getUserPermissions without tenants"),
                    e.toString());
        }
    }

    @ParameterizedTest
    @EnumSource
    void sendsTheContextOfTheClient(Operation operation) {
        answer(operation.reply);
        try (Permit client = builder().context(Map.of("region", "eu")).build()) {
            operation.call.apply(client.withTimeout(Duration.ofSeconds(20)).withScope("p", "e"));
        }
        assertTrue(sentBody().contains("\"context\":{\"region\":\"eu\"}"), sentBody());
    }

    @ParameterizedTest
    @EnumSource
    void leavesOutAnEmptyContext(Operation operation) {
        answer(operation.reply);
        operation.call.apply(permit);
        String body = sentBody().replace("\"context\":{\"tenant\":\"default\"}", "");
        assertFalse(body.contains("context"), body);
        assertFalse(body.contains("null"), body);
    }

    // Requests

    @Test
    void mergesContextsAndTheCallWins() {
        Map<String, @Nullable Object> shared =
                JsonValues.copy(
                        "context",
                        Map.of("a", 1, "b", 1, "n", 1, "o", Map.of("x", 1, "y", 1), "p", Map.of()));
        Map<String, @Nullable Object> own = new HashMap<>();
        own.put("b", 2);
        own.put("n", null);
        own.put("o", Map.of("y", 2, "z", 2));
        own.put("p", 2);
        answer("{\"allow\":[{\"allow\":true},{\"allow\":true}]}");
        try (Permit client = builder().context(shared).build()) {
            client.bulkCheck(List.of(CHECK.withContext(own), CHECK));
        }

        Map<String, @Nullable Object> first = Bodies.contextOf(sentBody(), 0);
        assertEquals(1L, first.get("a"));
        assertEquals(2L, first.get("b"));
        assertTrue(first.containsKey("n"));
        assertNull(first.get("n"));
        assertEquals(Map.of("x", 1L, "y", 2L, "z", 2L), first.get("o"));
        assertEquals(2L, first.get("p"));
        assertEquals(shared, Bodies.contextOf(sentBody(), 1));
    }

    @ParameterizedTest
    @EnumSource
    void sendsANumberOfAnySize(Operation operation) {
        answer(operation.reply);
        Map<String, Object> values =
                Map.of("n", List.of(1e20, Double.MAX_VALUE, new BigInteger("9".repeat(30))));
        try (Permit client = builder().context(values).build()) {
            operation.call.apply(client);
        }
        String sent = "[1.0E+20,1.7976931348623157E+308," + "9".repeat(30) + "]";
        assertTrue(sentBody().contains("\"n\":" + sent), sentBody());
    }

    @Test
    void sendsNumbersOfAnySizeInTheContextOfTheCall() {
        Map<String, Object> own = Map.of("n", 1e20);
        permit.check(USER, "read", BUDGET, own);
        permit.checkUrl(USER, "GET", URL, "acme", own);
        answer("{\"allow\":[{\"allow\":true}]}");
        permit.filterObjects(USER, "read", List.of("budget"), key -> BUDGET, own);
        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(USER, "read", BUDGET, own);
        answer("[]");
        permit.getUserTenants(USER, own);
        answer("{}");
        permit.getUserPermissions(UserPermissionsQuery.of(USER).withContext(own));
        answer(Operation.AUTHORIZED_USERS.reply);
        permit.getAuthorizedUsers("read", BUDGET, own);
        answer("{\"results\":[]}");
        permit.authZen().searchActions(EVALUATED.subject(), EVALUATED.resource(), own);
        assertEquals(8, server.requests().size());
        for (StubServer.Request request : server.requests()) {
            assertEquals(1, count("\"n\":1.0E+20", request.body()), request.line());
        }
    }

    private static int count(String part, String text) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    @Test
    void sendsNumbersOfAnySizeInAttributes() {
        Map<String, Object> values = Map.of("n", List.of(1e20, Double.MAX_VALUE));
        permit.check(
                USER.withAttributes(values),
                "read",
                BUDGET.withAttributes(values).withContext(values));
        assertEquals(3, count("\"n\":[1.0E+20,1.7976931348623157E+308]", sentBody()));
    }

    @Test
    void sendsNumbersOfAnySizeInPropertiesOfAuthZen() {
        Map<String, Object> values = Map.of("n", List.of(1e20, Double.MAX_VALUE));
        answer("{\"decision\":true}");
        permit.authZen()
                .evaluation(
                        AuthZenEvaluation.of(
                                        EVALUATED.subject().withProperties(values),
                                        "read",
                                        EVALUATED.resource().withProperties(values))
                                .withContext(values));
        assertEquals(3, count("\"n\":[1.0E+20,1.7976931348623157E+308]", sentBody()));
    }

    @Test
    void sendsOnlyWhatIsSet() {
        permit.check(USER, "read", BUDGET);
        assertEquals(SENT_CHECK.formatted(""), sentBody());
    }

    @Test
    void sendsEverythingThatIsSet() {
        User user =
                USER.withFirstName("John")
                        .withLastName("Doe")
                        .withEmail("j@example.com")
                        .withAttribute("level", 3)
                        .withAttribute("team", null);
        Resource resource =
                BUDGET.inTenant("acme")
                        .withAttribute("secret", false)
                        .withContext(Map.of("tenant", "other"));
        permit.check(user, "read", resource, Map.of("ip", "10.0.0.1"));
        assertEquals(
                """
                {"user":{"key":"john","first_name":"John","last_name":"Doe",\
                "email":"j@example.com","attributes":{"level":3,"team":null}},"action":"read",\
                "resource":{"type":"document","key":"budget","tenant":"acme",\
                "attributes":{"secret":false},"context":{"tenant":"other"}},\
                "context":{"ip":"10.0.0.1"}}\
                """,
                sentBody());
    }

    @Test
    void usesTheDefaultTenantOfTheClientOnlyForResourcesWithoutOne() {
        try (Permit client = builder().defaultTenant("acme").build()) {
            client.check(USER, "read", BUDGET);
            client.check(USER, "read", BUDGET.inTenant("other"));
        }
        String body = SENT_CHECK.formatted("");
        assertEquals(body.replace("default", "acme"), server.requests().get(0).body());
        assertEquals(body.replace("default", "other"), server.requests().get(1).body());
        assertThrows(IllegalArgumentException.class, () -> builder().defaultTenant(" "));
    }

    @ParameterizedTest
    @EnumSource(names = {"CHECK_ONE", "BULK", "FILTER", "AUTHORIZED_USERS"})
    void refusesResourceWithoutTenantIfThereIsNoDefault(Operation operation) {
        try (Permit client = builder().noDefaultTenant().build()) {
            Permit copy = client.withTimeout(Duration.ofSeconds(20)).withScope("p", "e");
            needsTenant(() -> operation.call.apply(client));
            needsTenant(() -> operation.call.apply(copy));
        }
    }

    /**
     * A new call that uses the default tenant fails here, also if it leaves out a missing one. It
     * belongs to the test above.
     */
    @ParameterizedTest
    @EnumSource(
            mode = EnumSource.Mode.EXCLUDE,
            names = {"CHECK_ONE", "BULK", "FILTER", "AUTHORIZED_USERS"})
    void sendsOtherCallsUnchangedIfThereIsNoDefault(Operation operation) {
        answer(operation.reply);
        answer(operation.reply);
        try (Permit client = builder().noDefaultTenant().build()) {
            operation.call.apply(client);
        }
        operation.call.apply(permit);
        String usual = server.requests().get(1).body();
        if (operation == Operation.ALL_TENANTS) {
            usual = usual.replace(",\"tenant\":\"default\"", "");
        }
        assertEquals(usual, server.requests().get(0).body());
    }

    @Test
    void refusesTheWholeCallIfOneResourceHasNoTenant() {
        Resource inAcme = BUDGET.inTenant("acme");
        CheckRequest complete = CheckRequest.of(USER, "read", inAcme);
        try (Permit client = builder().noDefaultTenant().build()) {
            needsTenant(() -> client.bulkCheck(List.of(complete, CHECK, complete)));
            needsTenant(() ->
                    client.filterObjects(
                            USER,
                            "read",
                            List.of("a", "b"),
                            key -> key.equals("a") ? inAcme : BUDGET));
        }
    }

    /** Only a custom policy reads the tenant in a context, so it does not say where to decide. */
    @Test
    void takesNoTenantFromAContextIfThereIsNoDefault() {
        Map<String, Object> context = Map.of("tenant", "acme");
        Resource budget = BUDGET.withContext(context);
        try (Permit client = builder().context(context).noDefaultTenant().build()) {
            needsTenant(() -> client.check(USER, "read", budget));
            needsTenant(() -> client.check(USER, "read", BUDGET, context));
            needsTenant(() -> client.bulkCheck(List.of(CHECK.withContext(context))));
            needsTenant(
                    () -> client.filterObjects(USER, "read", List.of("a"), key -> budget, context));
            needsTenant(() -> client.getAuthorizedUsers("read", budget, context));
        }
    }

    private void needsTenant(Executable call) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, call);
        assertTrue(e.getMessage().contains("inTenant(...)"), e.getMessage());
        assertEquals(0, server.requests().size());
    }

    @Test
    void sendsTheTenantOfTheResourceIfThereIsNoDefault() {
        Resource inAcme = BUDGET.inTenant("acme");
        String sent = SENT_CHECK.formatted("").replace("default", "acme");
        try (Permit client = builder().noDefaultTenant().build()) {
            client.check(USER, "read", inAcme);
            answer(Operation.BULK.reply);
            client.bulkCheck(List.of(CheckRequest.of(USER, "read", inAcme)));
            answer(Operation.FILTER.reply);
            client.filterObjects(USER, "read", List.of("a"), key -> inAcme);
            answer(Operation.AUTHORIZED_USERS.reply);
            client.getAuthorizedUsers("read", inAcme);
            answer(Operation.ALL_TENANTS.reply);
            client.checkInAllTenants(USER, "read", inAcme);
            client.check(USER, "read", BUDGET.inTenant("default"));
        }
        assertEquals(sent, server.requests().get(0).body());
        assertEquals("acme", server.requests().get(0).headers().get("x-tenant-id"));
        assertEquals("[" + sent + "]", server.requests().get(1).body());
        assertEquals("[" + sent + "]", server.requests().get(2).body());
        assertEquals("acme", sentResource(3).get("tenant"));
        assertEquals("acme", sentResource(4).get("tenant"));
        assertEquals(SENT_CHECK.formatted(""), server.requests().get(5).body());
    }

    @Test
    void usesTheLastSettingOfTheDefaultTenant() {
        try (Permit client = builder().defaultTenant("acme").noDefaultTenant().build()) {
            needsTenant(() -> client.check(USER, "read", BUDGET));
        }
        try (Permit client = builder().noDefaultTenant().defaultTenant("acme").build()) {
            client.check(USER, "read", BUDGET);
        }
        assertEquals("acme", sentResource(0).get("tenant"));
    }

    @Test
    void aRefusedOrLaterSettingDoesNotBringTheDefaultTenantBack() {
        Permit.Builder builder = builder().noDefaultTenant();
        assertThrows(IllegalArgumentException.class, () -> builder.defaultTenant(" "));
        try (Permit client = builder.build()) {
            builder.defaultTenant("acme");
            needsTenant(() -> client.check(USER, "read", BUDGET));
        }
    }

    @Test
    void sendsNothingForNoChecksIfThereIsNoDefault() {
        List<String> none = List.of();
        try (Permit client = builder().noDefaultTenant().build()) {
            assertEquals(List.of(), client.bulkCheck(List.of()));
            assertEquals(none, client.filterObjects(USER, "read", none, key -> BUDGET));
        }
        assertEquals(0, server.requests().size());
    }

    /** The PDP replaces only the tenant field for each tenant, so a copy would name a wrong one. */
    @Test
    void sendsNoCopyOfTheTenantToCheckInAllTenants() {
        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(
                USER, "read", BUDGET.inTenant("acme").withContext(Map.of("ip", "10.0.0.1")));
        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(
                USER, "read", BUDGET.inTenant("acme").withContext(Map.of("tenant", "own")));
        assertEquals(Map.of("ip", "10.0.0.1"), sentResource(0).get("context"));
        assertEquals("acme", sentResource(0).get("tenant"));
        assertEquals(Map.of("tenant", "own"), sentResource(1).get("context"));
    }

    private Map<?, ?> sentResource(int request) {
        String body = server.requests().get(request).body();
        return (Map<?, ?>) Bodies.object(body).get("resource");
    }

    @Test
    void sendsTheContextOfTheCall() {
        Map<String, Object> own = Map.of("ip", "10.0.0.1");
        permit.check(USER, "read", BUDGET, own);
        permit.checkUrl(USER, "GET", URL, "acme", own);
        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(USER, "read", BUDGET, own);
        answer("[]");
        permit.getUserTenants(USER, own);
        answer("{}");
        permit.getUserPermissions(UserPermissionsQuery.of(USER).withContext(own));
        assertEquals(5, server.requests().size());
        for (StubServer.Request request : server.requests()) {
            assertEquals(own, Bodies.object(request.body()).get("context"), request.line());
        }
    }

    @Test
    void sendsTypeWithoutKey() {
        permit.check(USER, "read", Resource.of("document"));
        assertEquals(SENT_CHECK.formatted("").replace("\"key\":\"budget\",", ""), sentBody());
    }

    @Test
    void sendsOtherBodies() {
        server.then(StubServer.reply(200, "{\"allow\":[{\"allow\":true},{\"allow\":true}]}"));
        permit.bulkCheck(List.of(CHECK, CHECK));
        assertEquals(
                "[" + SENT_CHECK.formatted("") + "," + SENT_CHECK.formatted("") + "]",
                server.requests().get(0).body());

        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(USER, "read", BUDGET);
        assertEquals(
                SENT_CHECK.formatted("").replace(",\"context\":{\"tenant\":\"default\"}", ""),
                server.requests().get(1).body());

        permit.checkUrl(USER, "GET", URL, "acme");
        assertEquals(
                """
                {"user":{"key":"john"},"http_method":"GET",\
                "url":"https://app.example.com/a?b=c","tenant":"acme"}\
                """,
                server.requests().get(2).body());

        answer("[]");
        permit.getUserTenants(USER);
        assertEquals("{\"user\":{\"key\":\"john\"}}", server.requests().get(3).body());

        answer("{}");
        permit.getUserPermissions(
                UserPermissionsQuery.of(USER)
                        .withTenants(List.of("acme"))
                        .withResources(List.of("document:budget"))
                        .withResourceTypes(List.of("document", "__tenant")));
        assertEquals(
                """
                {"user":{"key":"john"},"tenants":["acme"],"resources":["document:budget"],\
                "resource_types":["document","__tenant"]}\
                """,
                server.requests().get(4).body());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {" a ", "a/b", "../x", "a%2Fb", "a:b", "\u05d0\ud83d\ude00", "\"\\\n<&'"})
    void sendsUnusualKeysUnchanged(String key) {
        permit.check(User.of(key), key, Resource.of("document", key).inTenant(key));
        Map<String, @Nullable Object> body = Bodies.object(sentBody());
        assertEquals(key, body.get("action"));
        assertEquals(key, ((Map<?, ?>) body.get("user")).get("key"));
        assertEquals(key, ((Map<?, ?>) body.get("resource")).get("key"));
        assertEquals(key, ((Map<?, ?>) body.get("resource")).get("tenant"));
    }

    @Test
    void namesTheTenantInAHeaderForProxies() {
        permit.check(USER, "read", BUDGET);
        permit.checkUrl(USER, "GET", URL, "acme");
        assertEquals("default", server.requests().get(0).headers().get("x-tenant-id"));
        assertEquals("acme", server.requests().get(1).headers().get("x-tenant-id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a b", "\u00e9", "\u05d0", "a\r\nb"})
    void leavesOutTheHeaderForATenantThatItCannotHold(String tenant) {
        permit.check(USER, "read", BUDGET.inTenant(tenant));
        permit.checkUrl(USER, "GET", URL, tenant);
        for (StubServer.Request request : server.requests()) {
            assertFalse(request.headers().containsKey("x-tenant-id"), request.line());
        }
        assertEquals(tenant, sentResource(0).get("tenant"));
        assertEquals(tenant, Bodies.object(server.requests().get(1).body()).get("tenant"));
    }

    @Test
    void namesNoTenantInAHeaderForOtherCalls() {
        answer("{\"allow\":[{\"allow\":true}]}");
        permit.bulkCheck(List.of(CHECK));
        answer("{\"allowed_tenants\":[]}");
        permit.checkInAllTenants(USER, "read", BUDGET.inTenant("acme"));
        assertEquals(2, server.requests().size());
        for (StubServer.Request request : server.requests()) {
            assertFalse(request.headers().containsKey("x-tenant-id"), request.line());
        }
    }

    @Test
    void refusesBlankAndMissingKeys() {
        for (String blank : Arrays.asList("", " ", "\t\n", null)) {
            Class<? extends RuntimeException> type =
                    blank == null ? NullPointerException.class : IllegalArgumentException.class;
            assertThrows(type, () -> User.of(blank));
            assertThrows(type, () -> Resource.of(blank));
            assertThrows(type, () -> Resource.of("document", blank));
            assertThrows(type, () -> Resource.of(blank, "budget"));
            assertThrows(type, () -> BUDGET.inTenant(blank));
            assertThrows(type, () -> CheckRequest.of(USER, blank, BUDGET));
            assertThrows(type, () -> permit.check(USER, blank, BUDGET));
            assertThrows(type, () -> permit.checkUrl(USER, blank, URL, "acme"));
            assertThrows(type, () -> permit.checkUrl(USER, "GET", blank, "acme"));
            assertThrows(type, () -> permit.checkUrl(USER, "GET", URL, blank));
            UserPermissionsQuery query = UserPermissionsQuery.of(USER);
            assertThrows(type, () -> query.withTenants(Arrays.asList("acme", blank)));
            assertThrows(type, () -> query.withResources(Arrays.asList("a:b", blank)));
            assertThrows(type, () -> query.withResourceTypes(Arrays.asList("a", blank)));
        }
    }

    @Test
    void refusesKeyThatUtf8WouldChange() {
        assertThrows(IllegalArgumentException.class, () -> User.of("john\ud800"));
    }

    /** UTF-8 would send each of these as "fin?", which a rule can match. */
    @Test
    void refusesValueThatUtf8WouldChange() {
        String broken = "fin\ud800";
        Map<String, Object> value = Map.of("a", List.of(Map.of("b", broken)));
        Map<String, Object> name = Map.of("a", Map.of(broken, 1));
        for (User user :
                List.of(
                        USER.withAttributes(value),
                        USER.withAttributes(name),
                        USER.withEmail(broken),
                        USER.withFirstName(broken),
                        USER.withLastName(broken))) {
            refusesToSend(() -> permit.check(user, "read", BUDGET));
        }
        for (Resource resource :
                List.of(
                        BUDGET.withAttributes(value),
                        BUDGET.withAttributes(name),
                        BUDGET.withContext(value))) {
            refusesToSend(() -> permit.check(USER, "read", resource));
        }
        refusesToSend(() -> permit.check(USER, "read", BUDGET, value));
        refusesToSend(() -> permit.bulkCheck(List.of(CHECK, CHECK.withContext(name))));
        refusesToSend(() -> permit.checkUrl(USER, "GET", URL, "acme", value));
        assertEquals(0, server.requests().size());
    }

    private static void refusesToSend(Executable call) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, call);
        assertTrue(e.getMessage().contains("not valid Unicode"), e.getMessage());
        assertFalse(e.getMessage().contains("fin"), e.getMessage());
    }

    @Test
    void refusesFilterWithoutKeys() {
        UserPermissionsQuery query = UserPermissionsQuery.of(USER);
        assertThrows(IllegalArgumentException.class, () -> query.withTenants(List.of()));
        assertThrows(IllegalArgumentException.class, () -> query.withResources(List.of()));
        assertThrows(IllegalArgumentException.class, () -> query.withResourceTypes(List.of()));
    }

    @Test
    void refusesObjectWrittenAsType() {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> Resource.of("document:budget"));
        assertTrue(e.getMessage().contains("holds a colon"), e.getMessage());
    }
}
