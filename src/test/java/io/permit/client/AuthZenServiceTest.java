package io.permit.client;

import static io.permit.client.internal.StubServer.delayed;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Checks the AuthZEN calls. DecisionsTest checks what they have in common with the others. */
@Timeout(60)
class AuthZenServiceTest {
    private static final AuthZenSubject JOHN = AuthZenSubject.of("user", "john");
    private static final AuthZenResource BUDGET = AuthZenResource.of("document", "budget");
    private static final AuthZenEvaluation READ = AuthZenEvaluation.of(JOHN, "read", BUDGET);
    private static final Map<String, Object> CONTEXT = Map.of("ip", "10.0.0.1");
    private static final String SENT =
            """
            {"subject":{"type":"user","id":"john"},"action":{"name":"read"},\
            "resource":{"type":"document","id":"budget"}}\
            """;

    private StubServer server;
    private Permit permit;
    private AuthZenService authZen;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "{\"decision\":false}"));
        permit = builder().build();
        authZen = permit.authZen();
    }

    private Permit.Builder builder() {
        return Permit.builder()
                .environment(name -> null)
                .apiKey("canary-canary-canary")
                .pdpUrl(server.url());
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private void answer(String body) {
        server.then(reply(200, body));
    }

    private String sentBody(int index) {
        return server.requests().get(index).body();
    }

    private static void refused(Executable call) {
        assertThrows(UnexpectedResponseException.class, call);
    }

    // Metadata

    @Test
    void readsMetadata() {
        answer(
                """
                {"policy_decision_point":"http://pdp","access_evaluation_endpoint":"http://pdp/1",
                 "access_evaluations_endpoint":"http://pdp/2","search_subject_endpoint":"http://pdp/3",
                 "search_action_endpoint":"http://pdp/4","search_resource_endpoint":"http://pdp/5"}\
                """);
        AuthZenMetadata metadata = authZen.metadata();
        assertEquals(
                "GET /.well-known/authzen-configuration HTTP/1.1", server.requests().get(0).line());
        assertEquals("http://pdp", metadata.policyDecisionPoint());
        assertEquals("http://pdp/1", metadata.accessEvaluationEndpoint());
        assertEquals("http://pdp/2", metadata.accessEvaluationsEndpoint());
        assertEquals("http://pdp/3", metadata.searchSubjectEndpoint());
        assertEquals("http://pdp/4", metadata.searchActionEndpoint());
        assertEquals("http://pdp/5", metadata.searchResourceEndpoint());
        answer("{\"policy_decision_point\":\"http://pdp\"}");
        refused(authZen::metadata);
    }

    private AuthZenMetadata metadata(String pdp, String added) {
        String endpoints =
                "\"access_evaluation_endpoint\":\"u1\",\"access_evaluations_endpoint\":\"u2\","
                        + "\"search_subject_endpoint\":\"u3\",\"search_action_endpoint\":\"u4\","
                        + "\"search_resource_endpoint\":\"u5\"}";
        answer("{" + added + "\"policy_decision_point\":\"" + pdp + "\"," + endpoints);
        return authZen.metadata();
    }

    @Test
    void comparesMetadataByValueAndIgnoresWhatItDoesNotKnow() {
        AuthZenMetadata metadata = metadata("p", "");
        AuthZenMetadata same = metadata("p", "\"added\":[1],");
        assertEquals(metadata, same);
        assertEquals(metadata.hashCode(), same.hashCode());
        assertNotEquals(metadata, metadata("other", ""));
        assertNotEquals(metadata, "p");
        assertTrue(metadata.toString().contains("u5"), metadata.toString());
    }

    @Test
    void ignoresWhatItDoesNotKnowInAPageOfASearch() {
        answer(
                "{\"added\":1,\"results\":[{\"name\":\"a\"}],"
                        + "\"page\":{\"added\":{},\"next_token\":\"\"}}");
        assertEquals(List.of("a"), authZen.searchActions(JOHN, BUDGET));
    }

    // Evaluations

    @Test
    void sendsEvaluation() {
        answer("{\"decision\":true,\"context\":{\"reason\":\"role\"}}");
        AuthZenDecision decision = authZen.evaluation(READ);
        assertTrue(decision.decision());
        assertEquals(Map.of("reason", "role"), decision.context());
        assertEquals(SENT, sentBody(0));

        AuthZenDecision denied =
                authZen.evaluation(
                        AuthZenEvaluation.of(
                                        JOHN.withProperties(Map.of("email", "j@example.com")),
                                        "a/b",
                                        BUDGET.inTenant("acme"))
                                .withContext(CONTEXT));
        assertFalse(denied.decision());
        assertEquals(Map.of(), denied.context());
        assertEquals(
                """
                {"subject":{"type":"user","id":"john","properties":{"email":"j@example.com"}},\
                "action":{"name":"a/b"},"resource":{"type":"document","id":"budget",\
                "properties":{"tenant":"acme"}},"context":{"ip":"10.0.0.1"}}\
                """,
                sentBody(1));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"decision\":null}",
                "{\"decision\":\"true\"}",
                "{\"decision\":1}",
                "{\"Decision\":true}",
                "{\"allow\":true}",
                "{\"context\":{\"decision\":true}}",
                "{\"decision\":false,\"decision\":true}",
                "{\"decision\":true,\"context\":[]}",
                "[{\"decision\":true}]",
            })
    void refusesReplyThatIsNoDecision(String body) {
        answer(body);
        refused(() -> authZen.evaluation(READ));
        answer("{\"evaluations\":[" + body + "]}");
        refused(() -> authZen.evaluations(List.of(READ)));
    }

    @Test
    void sendsEvaluationsAndKeepsTheirOrder() {
        answer("{\"evaluations\":[{\"decision\":false},{\"decision\":true}]}");
        List<AuthZenDecision> decisions = authZen.evaluations(List.of(READ, READ));
        assertFalse(decisions.get(0).decision());
        assertTrue(decisions.get(1).decision());
        assertEquals("{\"evaluations\":[" + SENT + "," + SENT + "]}", sentBody(0));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"decision\":true}",
                "{\"evaluations\":null}",
                "{\"evaluations\":[]}",
                "{\"evaluations\":[{\"decision\":true}]}",
                "{\"evaluations\":[{\"decision\":true},null]}",
                "{\"evaluations\":[{\"decision\":true},{\"decision\":true},{\"decision\":true}]}",
            })
    void refusesEvaluationsThatDoNotMatchTheQuestions(String body) {
        answer(body);
        refused(() -> authZen.evaluations(List.of(READ, READ)));
    }

    @Test
    void sendsNothingWithoutEvaluations() {
        assertEquals(List.of(), authZen.evaluations(List.of()));
        assertEquals(0, server.requests().size());
        permit.close();
        assertThrows(IllegalStateException.class, () -> authZen.evaluations(List.of()));
    }

    // Searches

    @Test
    void searchesSubjects() {
        answer(
                """
                {"results":[{"type":"user","id":"b","properties":{"x":1}},{"type":"user","id":"a"}],
                 "page":{}}\
                """);
        List<AuthZenSubject> found = authZen.searchSubjects("user", "read", BUDGET, CONTEXT);
        assertEquals(
                List.of(
                        AuthZenSubject.of("user", "b").withProperties(Map.of("x", 1L)),
                        AuthZenSubject.of("user", "a")),
                found);
        assertEquals(
                """
                {"subject":{"type":"user"},"action":{"name":"read"},\
                "resource":{"type":"document","id":"budget"},"context":{"ip":"10.0.0.1"}}\
                """,
                sentBody(0));
        assertEquals(1, server.requests().size());
    }

    @Test
    void searchesSubjectsWithoutAContext() {
        answer("{\"results\":[{\"type\":\"user\",\"id\":\"a\"}]}");
        assertEquals(
                List.of(AuthZenSubject.of("user", "a")),
                authZen.searchSubjects("user", "read", BUDGET));
        assertFalse(sentBody(0).contains("context"), sentBody(0));
    }

    @Test
    void searchesResources() {
        answer("{\"results\":[{\"type\":\"document\",\"id\":\"budget\"}],\"page\":null}");
        assertEquals(List.of(BUDGET), authZen.searchResources(JOHN, "read", "document", CONTEXT));
        assertEquals(
                """
                {"subject":{"type":"user","id":"john"},"action":{"name":"read"},\
                "resource":{"type":"document"},"context":{"ip":"10.0.0.1"}}\
                """,
                sentBody(0));
    }

    private AuthZenResource found(String properties) {
        answer(
                "{\"results\":[{\"type\":\"document\",\"id\":\"budget\",\"properties\":"
                        + properties
                        + "}]}");
        return authZen.searchResources(JOHN, "read", "document").get(0);
    }

    /** The PDP takes the property for the tenant of the question. */
    @ParameterizedTest
    @ValueSource(strings = {"\"globex\"", "{\"name\":\"globex\"}", "[\"globex\"]", "1", "null"})
    void aStoredAttributeDoesNotChooseTheTenantOfAnEvaluation(String attribute) {
        AuthZenResource found = found("{\"title\":\"Budget\",\"tenant\":" + attribute + "}");
        assertEquals(Map.of("title", "Budget"), found.properties());
        assertNull(found.tenant());

        authZen.evaluation(AuthZenEvaluation.of(JOHN, "read", found));
        assertEquals(
                SENT.replace("\"budget\"", "\"budget\",\"properties\":{\"title\":\"Budget\"}"),
                sentBody(1));

        authZen.evaluation(AuthZenEvaluation.of(JOHN, "read", found.inTenant("acme")));
        assertEquals(
                SENT.replace(
                        "\"budget\"",
                        "\"budget\",\"properties\":{\"tenant\":\"acme\",\"title\":\"Budget\"}"),
                sentBody(2));
    }

    @Test
    void theTenantAndThePropertiesDoNotUndoEachOther() {
        Map<String, Object> title = Map.of("title", "Budget");
        AuthZenResource tenantFirst = BUDGET.inTenant("acme").withProperties(title);
        AuthZenResource tenantLast = BUDGET.withProperties(title).inTenant("acme");
        assertEquals(tenantFirst, tenantLast);
        assertEquals("acme", tenantFirst.tenant());
        assertEquals(title, tenantFirst.properties());
        assertEquals("acme", tenantFirst.withProperties(Map.of()).tenant());
        assertEquals(title, tenantFirst.inTenant("other").properties());
        assertEquals(tenantFirst, tenantFirst.withProperties(tenantFirst.properties()));

        for (AuthZenResource resource : List.of(tenantFirst, tenantLast)) {
            authZen.evaluation(AuthZenEvaluation.of(JOHN, "read", resource));
        }
        assertEquals(
                SENT.replace(
                        "\"budget\"",
                        "\"budget\",\"properties\":{\"tenant\":\"acme\",\"title\":\"Budget\"}"),
                sentBody(0));
        assertEquals(sentBody(0), sentBody(1));
    }

    @Test
    void sendsTheTenantOfEachResourceWithEveryPage() {
        Map<String, Object> title = Map.of("title", "Budget");
        AuthZenResource inAcme = BUDGET.withProperties(title).inTenant("acme");
        String acme =
                "\"resource\":{\"type\":\"document\",\"id\":\"budget\","
                        + "\"properties\":{\"tenant\":\"acme\",\"title\":\"Budget\"}}";
        List<Consumer<AuthZenService>> searches =
                List.of(
                        search -> search.searchSubjects("user", "read", inAcme),
                        search -> search.searchActions(JOHN, inAcme));
        for (Consumer<AuthZenService> search : searches) {
            answer("{\"results\":[],\"page\":{\"next_token\":\"t1\"}}");
            answer("{\"results\":[],\"page\":{\"next_token\":\"t2\"}}");
            answer("{\"results\":[]}");
            search.accept(authZen);
        }
        assertEquals(6, server.requests().size());
        for (int i = 0; i < 6; i++) assertTrue(sentBody(i).contains(acme), sentBody(i));

        answer("{\"evaluations\":[{\"decision\":true},{\"decision\":false},{\"decision\":true}]}");
        authZen.evaluations(
                List.of(
                        AuthZenEvaluation.of(JOHN, "read", inAcme),
                        READ,
                        AuthZenEvaluation.of(JOHN, "read", BUDGET.inTenant("globex"))));
        String none = "\"resource\":{\"type\":\"document\",\"id\":\"budget\"}";
        String globex = none.replace("}", ",\"properties\":{\"tenant\":\"globex\"}}");
        assertEquals(
                "{\"evaluations\":["
                        + SENT.replace(none, acme)
                        + ","
                        + SENT
                        + ","
                        + SENT.replace(none, globex)
                        + "]}",
                sentBody(6));
    }

    @Test
    void aFoundResourceOfAnyPageHasNoTenant() {
        String result = "{\"type\":\"document\",\"id\":\"budget\",\"properties\":{%s:\"globex\"}}";
        String first = result.formatted("\"tenant\"");
        String second = result.formatted("\"\\u0074enant\"");
        answer("{\"results\":[" + first + "],\"page\":{\"next_token\":\"t\"}}");
        answer("{\"results\":[" + second + "," + first + "]}");
        assertEquals(
                List.of(BUDGET, BUDGET, BUDGET), authZen.searchResources(JOHN, "read", "document"));
    }

    /** The PDP container then decides with the attributes that the object has now. */
    @Test
    void leavesOutTheAttributesOfAFoundResourceOnRequest() {
        AuthZenResource found = found("{\"title\":\"Budget\"}");
        assertEquals(BUDGET.inTenant("acme"), found.withProperties(Map.of()).inTenant("acme"));
        assertEquals(BUDGET.inTenant("acme"), found.inTenant("acme").withProperties(Map.of()));
        authZen.evaluation(
                AuthZenEvaluation.of(
                        JOHN, "read", found.withProperties(Map.of()).inTenant("acme")));
        assertEquals(
                SENT.replace("\"budget\"", "\"budget\",\"properties\":{\"tenant\":\"acme\"}"),
                sentBody(1));
    }

    @Test
    void keepsEveryOtherPropertyOfAFoundResource() {
        assertEquals(BUDGET, found("{\"tenant\":\"globex\"}"));
        AuthZenResource found =
                found("{\"Tenant\":\"a\",\"owner\":{\"tenant\":\"b\"},\"none\":null}");
        Map<String, Object> expected = new HashMap<>();
        expected.put("Tenant", "a");
        expected.put("owner", Map.of("tenant", "b"));
        expected.put("none", null);
        assertEquals(expected, found.properties());
        assertThrows(
                UnsupportedOperationException.class, () -> found.properties().put("tenant", "c"));
    }

    @Test
    void searchesActions() {
        answer("{\"results\":[{\"name\":\"document:read\"},{\"name\":\"document:edit\"}]}");
        assertEquals(
                List.of("document:read", "document:edit"),
                authZen.searchActions(JOHN, BUDGET, CONTEXT));
        assertEquals(
                """
                {"subject":{"type":"user","id":"john"},"resource":{"type":"document","id":"budget"},\
                "context":{"ip":"10.0.0.1"}}\
                """,
                sentBody(0));
    }

    @Test
    void readsEveryPageOfASearch() {
        answer("{\"results\":[{\"name\":\"a\"}],\"page\":{\"next_token\":\"t1\"}}");
        answer("{\"results\":[],\"page\":{\"next_token\":\"t2\"}}");
        answer("{\"results\":[{\"name\":\"b\"}],\"page\":{\"next_token\":\"\"}}");
        assertEquals(List.of("a", "b"), authZen.searchActions(JOHN, BUDGET));
        assertEquals(3, server.requests().size());
        assertFalse(sentBody(0).contains("page"));
        assertTrue(sentBody(1).endsWith(",\"page\":{\"next_token\":\"t1\"}}"), sentBody(1));
        assertTrue(sentBody(2).endsWith(",\"page\":{\"next_token\":\"t2\"}}"), sentBody(2));
    }

    @Test
    void refusesPagesThatNeverEnd() {
        String page = "{\"results\":[{\"name\":\"a\"}],\"page\":{\"next_token\":\"t\"}}";
        answer(page);
        answer(page);
        refused(() -> authZen.searchActions(JOHN, BUDGET));
        assertEquals(2, server.requests().size());
    }

    @Test
    void closeBetweenTwoPagesIsALostConnection() {
        List<Consumer<AuthZenService>> searches =
                List.of(
                        search -> search.searchSubjects("user", "read", BUDGET),
                        search -> search.searchResources(JOHN, "read", "document"),
                        search -> search.searchActions(JOHN, BUDGET));
        for (Consumer<AuthZenService> search : searches) {
            answer("{\"results\":[],\"page\":{\"next_token\":\"t\"}}");
            AtomicReference<Permit> client = new AtomicReference<>();
            PermitTest.Lines closing =
                    new PermitTest.Lines() {
                        @Override
                        public void log(Level level, String text) {
                            client.get().close();
                        }
                    };
            client.set(builder().logger(closing).build());
            AuthZenService closed = client.get().authZen();
            String message =
                    assertThrows(PermitConnectionException.class, () -> search.accept(closed))
                            .getMessage();
            assertTrue(message.contains("the client was closed"), message);
            assertThrows(IllegalStateException.class, () -> search.accept(closed));
        }
        assertEquals(3, server.requests().size());
    }

    @Test
    void oneTimeoutCoversEveryPageOfASearch() {
        int pages = 20;
        for (int i = 0; i < pages; i++) {
            String page = "{\"results\":[],\"page\":{\"next_token\":\"" + i + "\"}}";
            server.then(delayed(100, reply(200, page)));
        }
        answer("{\"results\":[]}");
        try (Permit client = builder().timeout(Duration.ofMillis(500)).build()) {
            AuthZenService slow = client.authZen();
            String message =
                    assertThrows(
                                    PermitTimeoutException.class,
                                    () -> slow.searchActions(JOHN, BUDGET))
                            .getMessage();
            assertTrue(message.contains("within 500 ms"), message);
        }
        assertTrue(server.requests().size() < pages);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "[]",
                "{\"results\":null}",
                "{\"results\":{}}",
                "{\"results\":[null]}",
                "{\"results\":[{}]}",
                "{\"results\":[{\"type\":\"document\"}]}",
                "{\"results\":[{\"id\":\"a\"}]}",
                "{\"results\":[{\"name\":null}]}",
                "{\"results\":[],\"page\":{\"next_token\":1}}",
                "{\"results\":[],\"page\":[]}",
            })
    void refusesOtherRepliesToASearch(String body) {
        answer(body);
        refused(() -> authZen.searchSubjects("user", "read", BUDGET));
        answer(body);
        refused(() -> authZen.searchResources(JOHN, "read", "document"));
        answer(body);
        refused(() -> authZen.searchActions(JOHN, BUDGET));
    }

    // Arguments

    @Test
    void refusesBlankKeysAndObjectsWrittenAsType() {
        List<Executable> calls =
                List.of(
                        () -> AuthZenSubject.of("", "john"),
                        () -> AuthZenSubject.of("user", " "),
                        () -> AuthZenResource.of(""),
                        () -> AuthZenResource.of("document", ""),
                        () -> AuthZenResource.of("document:budget"),
                        () -> BUDGET.inTenant(""),
                        () -> BUDGET.inTenant(" "),
                        () -> AuthZenEvaluation.of(JOHN, " ", BUDGET),
                        () -> authZen.searchSubjects(" ", "read", BUDGET),
                        () -> authZen.searchSubjects("user", " ", BUDGET),
                        () -> authZen.searchResources(JOHN, " ", "document"),
                        () -> authZen.searchResources(JOHN, "read", "document:budget"));
        for (Executable call : calls) assertThrows(IllegalArgumentException.class, call);
        assertThrows(NullPointerException.class, () -> BUDGET.inTenant(null));
        assertEquals(0, server.requests().size());
    }

    @Test
    void refusesTheTenantAsAProperty() {
        for (Object tenant : Arrays.asList("acme", "", 42, Map.of("key", "acme"), null)) {
            Map<String, Object> stored = new HashMap<>(Map.of("title", "Budget"));
            stored.put("tenant", tenant);
            for (AuthZenResource resource : List.of(BUDGET, BUDGET.inTenant("acme"))) {
                String message =
                        assertThrows(
                                        IllegalArgumentException.class,
                                        () -> resource.withProperties(stored),
                                        () -> "tenant " + tenant)
                                .getMessage();
                assertTrue(message.contains("inTenant(...)"), message);
            }
        }
    }
}
