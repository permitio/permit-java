package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.MissingUserPolicy;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleAssignmentDetailedRead;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.RoleAssignmentRemove;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

class RoleAssignmentsServiceTest extends RoleServiceTestBase {
    private static final String ASSIGNMENTS = "/v2/facts/p/e/role_assignments";
    private static final String ASSIGNMENT =
            """
            {"user": "ann", "role": "editor", "tenant": "acme",
             "resource_instance": "document:doc-1", "resource_instance_id": "5",
             "user_id": "2", "role_id": "3", "tenant_id": "4",\
            """
                    + COMMON
                    + "}";
    private static final String DETAILED =
            """
            {"user": {"id": "2", "key": "ann"}, "role": {"id": "3", "key": "admin", "name": "Admin"},
             "tenant": {"id": "4", "key": "acme", "name": "Acme"}, "resource_instance": null,\
            """
                    + COMMON
                    + "}";
    private static final String IN_TENANT =
            "{\"role\":\"admin\",\"tenant\":\"acme\",\"user\":\"ann\"}";
    private static final String ON_INSTANCE =
            "{\"resource_instance\":\"document:doc-1\",\"role\":\"editor\",\"tenant\":\"acme\","
                    + "\"user\":\"bob\"}";

    private static List<RoleAssignmentCreate> toAssign() {
        return List.of(
                RoleAssignmentCreate.builder("admin", "ann").tenant("acme").build(),
                RoleAssignmentCreate.builder("editor", "bob")
                        .tenant("acme")
                        .resourceInstance("document:doc-1")
                        .build());
    }

    private static List<RoleAssignmentRemove> toUnassign() {
        return List.of(
                RoleAssignmentRemove.builder("admin", "ann", "acme").build(),
                RoleAssignmentRemove.builder("editor", "bob", "acme")
                        .resourceInstance("document:doc-1")
                        .build());
    }

    @Test
    void lists() {
        server.then(reply(200, "{\"data\": [" + ASSIGNMENT + "], \"total_count\": 7}"));
        RoleAssignmentListOptions options =
                RoleAssignmentListOptions.builder()
                        .users(List.of("ann", "c&d"))
                        .roles(List.of("editor"))
                        .tenants(List.of("acme"))
                        .resource("document")
                        .resourceInstance("document:doc-1")
                        .includeTotalCount(true)
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();
        Page<RoleAssignmentRead> page = permit.roleAssignments().list(options);
        assertEquals("document:doc-1", page.items().get(0).resourceInstance());
        assertEquals(7, page.totalCount());
        assertSent(
                "GET "
                        + ASSIGNMENTS
                        + "?user=ann&user=c%26d&role=editor&tenant=acme&resource=document"
                        + "&resource_instance=document%3Adoc-1&include_total_count=true"
                        + "&page=2&per_page=5",
                "");
    }

    @Test
    void refusesABlankFilter() {
        RoleAssignmentListOptions.Builder options = RoleAssignmentListOptions.builder();
        List<String> blank = List.of("ann", "");
        assertThrows(IllegalArgumentException.class, () -> options.users(blank));
        assertThrows(IllegalArgumentException.class, () -> options.roles(blank));
        assertThrows(IllegalArgumentException.class, () -> options.tenants(blank));
        assertThrows(IllegalArgumentException.class, () -> options.resource(" "));
        assertThrows(IllegalArgumentException.class, () -> options.resourceInstance(""));
    }

    @Test
    void readsAll() {
        server.then(reply(200, "[" + ASSIGNMENT + "]"), reply(200, "[]"));
        RoleAssignmentListOptions options =
                RoleAssignmentListOptions.builder().tenants(List.of("acme")).build();
        assertEquals(1, permit.roleAssignments().all(options).stream().count());
        assertRequest(0, "GET " + ASSIGNMENTS + "?tenant=acme&page=1&per_page=1000", "");
        assertRequest(1, "GET " + ASSIGNMENTS + "?tenant=acme&page=2&per_page=1000", "");
    }

    @Test
    void listsDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "], \"total_count\": 1}"));
        RoleAssignmentListOptions options =
                RoleAssignmentListOptions.builder()
                        .users(List.of("ann"))
                        .includeTotalCount(true)
                        .build();
        Page<RoleAssignmentDetailedRead> page = permit.roleAssignments().listDetailed(options);
        assertEquals("ann", page.items().get(0).user().key());
        assertEquals("Admin", page.items().get(0).role().name());
        assertEquals(1, page.totalCount());
        assertSent("GET " + ASSIGNMENTS + "/detailed?user=ann&page=1", "");
    }

    @Test
    void readsAllDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "]}"), reply(200, "{\"data\": []}"));
        RoleAssignmentListOptions options = RoleAssignmentListOptions.builder().build();
        assertEquals(1, permit.roleAssignments().allDetailed(options).stream().count());
        assertRequest(0, "GET " + ASSIGNMENTS + "/detailed?page=1&per_page=1000", "");
        assertRequest(1, "GET " + ASSIGNMENTS + "/detailed?page=2&per_page=1000", "");
    }

    @Test
    void assigns() {
        server.then(reply(201, ASSIGNMENT));
        assertEquals("editor", permit.roleAssignments().assign(toAssign().get(1)).role());
        assertSent("POST " + ASSIGNMENTS, ON_INSTANCE);
    }

    @Test
    void assignsAgainAfterAnUnclearFailure() {
        assertSentAgain(ASSIGNMENT, () -> permit.roleAssignments().assign(toAssign().get(0)));
    }

    /** The API answers 409 while it is still at work on the first request. */
    @Test
    void assignsAgainWhileTheFirstRequestStillRuns() {
        server.then(StubServer.drop(), reply(409, "{}"), reply(200, ASSIGNMENT));
        permit.roleAssignments().assign(toAssign().get(0));
        assertEquals(3, server.requests().size());
    }

    /** The API answers 409 the second time, so the caller would see a conflict with itself. */
    @Test
    void addsAUserToATenantOnlyOnce() {
        RoleAssignmentCreate member =
                RoleAssignmentCreate.builder("__role_tenant_association", "ann")
                        .tenant("acme")
                        .build();
        assertSentOnce(() -> permit.roleAssignments().assign(member));
    }

    @Test
    void unassigns() {
        server.then(reply(204, ""));
        permit.roleAssignments().unassign(toUnassign().get(0));
        assertSent("DELETE " + ASSIGNMENTS, IN_TENANT);
    }

    @Test
    void assignsInBulk() {
        server.then(reply(200, "{\"assignments_created\": 2}"));
        assertEquals(2, permit.roleAssignments().bulkAssign(toAssign()).assignmentsCreated());
        assertSent(
                "POST " + ASSIGNMENTS + "/bulk?missing_user_policy=fail",
                "[" + IN_TENANT + "," + ON_INSTANCE + "]");
    }

    @Test
    void assignsInBulkAgainAfterAnUnclearFailure() {
        assertSentAgain(
                "{\"assignments_created\": 0}",
                () -> permit.roleAssignments().bulkAssign(toAssign()));
    }

    @Test
    void reportsHowManyOfABulkCallWereAssigned() {
        server.then(reply(200, "{\"assignments_created\": 1}"));
        long created =
                permit.roleAssignments()
                        .bulkAssign(toAssign(), MissingUserPolicy.IGNORE)
                        .assignmentsCreated();
        assertEquals(1, created);
        assertSent(
                "POST " + ASSIGNMENTS + "/bulk?missing_user_policy=ignore",
                "[" + IN_TENANT + "," + ON_INSTANCE + "]");
    }

    @Test
    void reportsThatAMissingUserFailsABulkCall() {
        server.then(reply(404, "{\"error_code\": \"NOT_FOUND\", \"message\": \"No user bob\"}"));
        assertThrows(
                NotFoundException.class, () -> permit.roleAssignments().bulkAssign(toAssign()));
    }

    @Test
    void reportsHowManyOfABulkCallWereUnassigned() {
        server.then(reply(200, "{\"assignments_removed\": 1}"));
        assertEquals(1, permit.roleAssignments().bulkUnassign(toUnassign()).assignmentsRemoved());
        assertSent("DELETE " + ASSIGNMENTS + "/bulk", "[" + IN_TENANT + "," + ON_INSTANCE + "]");
    }

    @Test
    void reportsThatTheApiRefusesEmptyBulkCalls() {
        StubServer.Handler refusal = reply(400, "{\"detail\": \"No operations requested\"}");
        server.then(refusal, refusal);
        RoleAssignmentsService assignments = permit.roleAssignments();
        PermitApiException assigning =
                assertThrows(PermitApiException.class, () -> assignments.bulkAssign(List.of()));
        PermitApiException unassigning =
                assertThrows(PermitApiException.class, () -> assignments.bulkUnassign(List.of()));
        assertEquals(400, assigning.status());
        assertEquals(400, unassigning.status());
        assertRequest(0, "POST " + ASSIGNMENTS + "/bulk?missing_user_policy=fail", "[]");
        assertRequest(1, "DELETE " + ASSIGNMENTS + "/bulk", "[]");
    }

    @Test
    void waitsThroughThePdp() {
        server.then(
                reply(200, ASSIGNMENT), reply(204, ""), reply(200, "{\"assignments_created\": 2}"));
        try (Permit client =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .pdpUrl(server.url())
                        .factsViaPdp(true)
                        .build()) {
            RoleAssignmentsService assignments = client.roleAssignments();
            RoleAssignmentsService waiting = assignments.waitForSync(Duration.ofSeconds(5));
            waiting.assign(toAssign().get(0));
            assignments
                    .waitForSync(Duration.ofSeconds(2), SyncPolicy.FAIL)
                    .unassign(toUnassign().get(0));
            assignments.bulkAssign(toAssign());
            assertThrows(IllegalStateException.class, () -> waiting.bulkAssign(toAssign()));
            assertThrows(IllegalStateException.class, () -> waiting.bulkUnassign(toUnassign()));
        }
        List<StubServer.Request> requests = server.requests();
        assertEquals(3, requests.size());
        assertRequest(0, "POST /facts/role_assignments", IN_TENANT);
        assertEquals("5", requests.get(0).headers().get("X-Wait-Timeout"));
        assertRequest(1, "DELETE /facts/role_assignments", IN_TENANT);
        assertEquals("2", requests.get(1).headers().get("X-Wait-Timeout"));
        assertEquals("fail", requests.get(1).headers().get("X-Timeout-Policy"));
        assertRequest(
                2,
                "POST /facts/role_assignments/bulk?missing_user_policy=fail",
                "[" + IN_TENANT + "," + ON_INSTANCE + "]");
        assertNull(requests.get(2).headers().get("X-Wait-Timeout"));
    }
}
