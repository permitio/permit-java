package io.permit.client;

import static io.permit.client.internal.StubServer.delayed;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.PolicyGuardConditionSet;
import io.permit.client.model.PolicyGuardRuleCreate;
import io.permit.client.model.PolicyGuardRuleItem;
import io.permit.client.model.PolicyGuardRuleRead;
import io.permit.client.model.PolicyGuardScopeAssociate;
import io.permit.client.model.PolicyGuardScopeCreate;
import io.permit.client.model.PolicyGuardScopeDetailCreate;
import io.permit.client.model.PolicyGuardScopeRead;
import io.permit.client.model.TaskResultPolicyGuardScopeRead;
import io.permit.client.model.TaskStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

@Timeout(60)
class PolicyGuardsServiceTest {
    private static final String SCOPES = "/v2/policy_guards/scopes";
    private static final ListOptions SECOND_PAGE = ListOptions.builder().page(2).perPage(5).build();
    private static final ListOptions FIRST_PAGE = ListOptions.builder().build();
    private static final PolicyGuardScopeAssociate PROJECT =
            PolicyGuardScopeAssociate.builder("p1").build();
    private static final PolicyGuardRuleCreate NEW_RULE =
            PolicyGuardRuleCreate.builder("doc", "read", true).roleKey("viewer").build();

    /** The API writes IDs without dashes. */
    private static final String SCOPE =
            """
            {"id": "35e2a6ea1d3942bd8af03cfed98eb156", "key": "main", "organization_id": "o",
             "policy_guard_scope_details": [{"project_id": "35e2a6ea1d3942bd8af03cfed98eb157"}]}
            """;

    private static final String RULE =
            """
            {"id": "35e2a6ea1d3942bd8af03cfed98eb158", "scope_id": "s", "organization_id": "o",
             "resource_key": "doc", "action_key": "read", "is_allowed": true, "role_key": null,
             "user_set": {"key": "staff", "attribute": "team", "operator": "equals",
                          "value": "a"},
             "resource_set": null}
            """;

    private static final String DONE =
            "{\"task_id\": \"t\", \"status\": \"success\", \"result\": " + SCOPE + "}";

    private StubServer server;
    private Permit permit;
    private PolicyGuardsService guards;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        // No scope: a policy guard belongs to the organization, so nothing may look one up.
        permit = Permit.builder().apiKey("canary-canary-canary").apiUrl(server.url()).build();
        guards = permit.policyGuards();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private void assertSent(String method, String path, String body) {
        assertEquals(1, server.requests().size());
        StubServer.Request request = server.requests().get(0);
        assertEquals(method + " " + SCOPES + path + " HTTP/1.1", request.line());
        assertEquals(body, request.body());
    }

    private void assertAllRead(String path) {
        assertEquals(
                List.of(
                        "GET " + SCOPES + path + "?page=1&per_page=100 HTTP/1.1",
                        "GET " + SCOPES + path + "?page=2&per_page=100 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
    }

    @Test
    void listsScopes() {
        server.then(reply(200, "[" + SCOPE + "]"));
        Page<PolicyGuardScopeRead> page = guards.listScopes(SECOND_PAGE);
        assertEquals("main", page.items().get(0).key());
        assertSent("GET", "?page=2&per_page=5", "");
    }

    @Test
    void readsAllScopes() {
        server.then(reply(200, "[" + SCOPE + "]"), reply(200, "[]"));
        assertEquals(1, guards.allScopes(FIRST_PAGE).stream().count());
        assertAllRead("");
    }

    @Test
    void getsAScope() {
        server.then(reply(200, SCOPE));
        PolicyGuardScopeRead scope = guards.getScope("a b");
        assertEquals("35e2a6ea1d3942bd8af03cfed98eb156", scope.id());
        assertNotNull(scope.policyGuardScopeDetails());
        assertEquals(
                "35e2a6ea1d3942bd8af03cfed98eb157",
                scope.policyGuardScopeDetails().get(0).projectId());
        assertSent("GET", "/a%20b", "");
    }

    @Test
    void createsAScope() {
        server.then(reply(200, SCOPE));
        PolicyGuardScopeCreate create =
                PolicyGuardScopeCreate.builder("main")
                        .policyGuardScopeDetails(
                                List.of(PolicyGuardScopeDetailCreate.builder("p1").build()))
                        .build();
        assertEquals("main", guards.createScope(create).key());
        assertSent(
                "POST",
                "",
                "{\"key\":\"main\",\"policy_guard_scope_details\":[{\"project_id\":\"p1\"}]}");
    }

    @Test
    void deletesAScope() {
        server.then(reply(204, ""));
        guards.deleteScope("a b");
        assertSent("DELETE", "/a%20b", "");
    }

    @Test
    void associatesAProject() {
        server.then(reply(200, DONE));
        TaskResultPolicyGuardScopeRead task =
                guards.associateProject("a b", PROJECT, Duration.ofSeconds(5));
        assertEquals(TaskStatus.SUCCESS, task.status());
        assertNotNull(task.result());
        assertEquals("main", task.result().key());
        assertSent("POST", "/a%20b/associate?wait=5", "{\"project_id\":\"p1\"}");
    }

    @Test
    void disassociatesAProject() {
        server.then(reply(204, ""));
        guards.disassociateProject("a b", PROJECT);
        assertSent("DELETE", "/a%20b/disassociate", "{\"project_id\":\"p1\"}");
    }

    @Test
    void listsRules() {
        server.then(reply(200, "[" + RULE + "]"));
        PolicyGuardRuleRead rule = guards.listRules("a b", SECOND_PAGE).items().get(0);
        assertTrue(rule.isAllowed());
        assertNull(rule.roleKey());
        assertNotNull(rule.userSet());
        assertEquals("staff", rule.userSet().key());
        assertSent("GET", "/a%20b/rules?page=2&per_page=5", "");
    }

    @Test
    void readsAllRules() {
        server.then(reply(200, "[" + RULE + "]"), reply(200, "[]"));
        assertEquals(1, guards.allRules("a b", FIRST_PAGE).stream().count());
        assertAllRead("/a%20b/rules");
    }

    @Test
    void createsARule() {
        server.then(reply(200, DONE));
        TaskResultPolicyGuardScopeRead task =
                guards.createRule("a b", NEW_RULE, Duration.ofMillis(1500));
        assertEquals("t", task.taskId());
        assertSent(
                "POST",
                "/a%20b/rules?wait=1.5",
                "{\"action_key\":\"read\",\"is_allowed\":true,\"resource_key\":\"doc\","
                        + "\"role_key\":\"viewer\"}");
    }

    @Test
    void deletesARule() {
        server.then(reply(204, ""));
        PolicyGuardConditionSet staff =
                PolicyGuardConditionSet.builder("staff", "team", "equals", "a").build();
        guards.deleteRule("a b", PolicyGuardRuleItem.builder("doc", "read").userSet(staff).build());
        assertSent(
                "DELETE",
                "/a%20b/rules",
                "{\"action_key\":\"read\",\"resource_key\":\"doc\",\"user_set\":"
                        + "{\"attribute\":\"team\",\"key\":\"staff\","
                        + "\"operator\":\"equals\",\"value\":\"a\"}}");
    }

    @Test
    void returnsATaskThatIsNotDone() {
        server.then(reply(200, "{\"task_id\": \"t\", \"status\": \"processing\"}"));
        TaskResultPolicyGuardScopeRead task = guards.createRule("s", NEW_RULE, Duration.ZERO);
        assertEquals(TaskStatus.PROCESSING, task.status());
        assertNull(task.result());
        assertFalse(server.requests().get(0).line().contains("wait"));
    }

    @Test
    void sendsTheLongestWaitInSeconds() {
        server.then(reply(200, DONE));
        guards.associateProject("s", PROJECT, Duration.ofMinutes(1));
        assertSent("POST", "/s/associate?wait=60", "{\"project_id\":\"p1\"}");
    }

    @Test
    void returnsATaskThatFailed() {
        server.then(
                reply(
                        200,
                        """
                        {"task_id": "t", "status": "failure", "result": null,
                         "error": {"id": "e", "title": "Failed", "error_code": "UNEXPECTED_ERROR",
                                   "message": "No such project"}}
                        """));
        TaskResultPolicyGuardScopeRead task =
                guards.associateProject("s", PROJECT, Duration.ofSeconds(1));
        assertEquals(TaskStatus.FAILURE, task.status());
        assertNotNull(task.error());
        assertEquals("No such project", task.error().message());
    }

    @Test
    void takesTheLongestWait() {
        server.then(reply(200, DONE));
        assertEquals("t", guards.createRule("s", NEW_RULE, Duration.ofSeconds(60)).taskId());
        assertTrue(server.requests().get(0).line().contains("wait=60 "));
    }

    @Test
    void givesTheServerTheWaitOnTopOfTheTimeout() {
        PolicyGuardsService hurried = permit.withTimeout(Duration.ofMillis(300)).policyGuards();
        Duration wait = Duration.ofSeconds(20);
        server.then(delayed(900, reply(200, DONE)), delayed(900, reply(200, DONE)));
        assertEquals("t", hurried.associateProject("s", PROJECT, wait).taskId());
        assertEquals("t", hurried.createRule("s", NEW_RULE, wait).taskId());
    }

    @Test
    void refusesWhatItCannotSend() {
        Duration negative = Duration.ofMillis(-1);
        Duration tooLong = Duration.ofSeconds(60).plusNanos(1);
        List<Executable> calls =
                List.of(
                        () -> guards.getScope("a/b"),
                        () -> guards.deleteScope(".."),
                        () -> guards.listRules("", FIRST_PAGE),
                        () -> guards.disassociateProject("a/b", PROJECT),
                        () -> guards.associateProject("s", PROJECT, negative),
                        () -> guards.createRule("s", NEW_RULE, negative),
                        () -> guards.associateProject("s", PROJECT, tooLong),
                        () -> guards.createRule("s", NEW_RULE, tooLong));
        for (Executable call : calls) assertThrows(IllegalArgumentException.class, call);
        assertTrue(server.requests().isEmpty());
    }
}
