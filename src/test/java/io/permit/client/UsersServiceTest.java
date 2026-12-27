package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.SearchOperator;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;
import io.permit.client.model.UserRoleCreate;
import io.permit.client.model.UserRoleRemove;
import io.permit.client.model.UserUpdate;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

class UsersServiceTest extends RoleServiceTestBase {
    private static final String USERS = "/v2/facts/p/e/users";
    private static final String BULK = "/v2/facts/p/e/bulk/users";
    private static final String ASSIGNMENTS = "/v2/facts/p/e/role_assignments";
    private static final String USER =
            """
            {"key": "a|b", "email": "a@example.com",
             "roles": [{"role": "admin", "tenant": "acme"}],\
            """
                    + COMMON
                    + "}";
    private static final String ASSIGNMENT =
            """
            {"user": "a|b", "role": "admin", "tenant": "acme",
             "user_id": "2", "role_id": "3", "tenant_id": "4",\
            """
                    + COMMON
                    + "}";
    private static final String CONFLICT =
            "{\"error_code\": \"DUPLICATE_ENTITY\", \"message\": \"The user exists\"}";
    private static final String WITH_ROLES =
            "{\"email\":\"a@example.com\",\"key\":\"a|b\",\"role_assignments\":["
                    + "{\"role\":\"admin\",\"tenant\":\"acme\"},"
                    + "{\"resource_instance\":\"document:doc-1\",\"role\":\"editor\"}]}";

    private static UserCreate withRoles() {
        return UserCreate.builder("a|b")
                .email("a@example.com")
                .roleAssignments(
                        List.of(
                                UserRoleCreate.builder("admin").tenant("acme").build(),
                                UserRoleCreate.builder("editor")
                                        .resourceInstance("document:doc-1")
                                        .build()))
                .build();
    }

    private static UserCreate user(String key) {
        return UserCreate.builder(key).build();
    }

    @Test
    void lists() {
        server.then(reply(200, "{\"data\": [" + USER + "], \"total_count\": 7}"));
        UserListOptions options =
                UserListOptions.builder()
                        .search("a b")
                        .searchOperator(SearchOperator.STARTSWITH)
                        .role("admin")
                        .includeResourceInstanceRoles(true)
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();
        Page<UserRead> page = permit.users().list(options);
        assertEquals("a|b", page.items().get(0).key());
        assertEquals(7, page.totalCount());
        assertSent(
                "GET "
                        + USERS
                        + "?search=a%20b&search_operator=startswith&role=admin"
                        + "&include_resource_instance_roles=true&page=2&per_page=5",
                "");
    }

    @Test
    void listsUsersWithoutRoles() {
        server.then(reply(200, "{\"data\": []}"));
        permit.users().list(UserListOptions.builder().role("").build());
        assertSent("GET " + USERS + "?role=&page=1", "");
    }

    @Test
    void sendsAnEmptySearch() {
        server.then(reply(200, "{\"data\": []}"));
        permit.users().list(UserListOptions.builder().search("").build());
        assertSent("GET " + USERS + "?search=&page=1", "");
    }

    @Test
    void readsAll() {
        server.then(reply(200, "{\"data\": [" + USER + "]}"), reply(200, "{\"data\": []}"));
        Paged<UserRead> users = permit.users().all(UserListOptions.builder().build());
        assertEquals(List.of("a|b"), users.stream().map(UserRead::key).toList());
        assertRequest(0, "GET " + USERS + "?page=1&per_page=100", "");
        assertRequest(1, "GET " + USERS + "?page=2&per_page=100", "");
    }

    @Test
    void gets() {
        server.then(reply(200, USER));
        UserRead user = permit.users().get("a|b");
        assertEquals("a@example.com", user.email());
        assertEquals("admin", user.roles().get(0).role());
        assertSent("GET " + USERS + "/a%7Cb", "");
    }

    @Test
    void creates() {
        server.then(reply(201, USER));
        assertEquals("a|b", permit.users().create(withRoles()).key());
        assertSent("POST " + USERS, WITH_ROLES);
    }

    @Test
    void updates() {
        server.then(reply(200, USER));
        UserUpdate update = UserUpdate.builder().firstName("Ann").clearLastName().build();
        assertEquals("a|b", permit.users().update("a|b", update).key());
        assertSent("PATCH " + USERS + "/a%7Cb", "{\"first_name\":\"Ann\",\"last_name\":null}");
    }

    @Test
    void syncsWithRoleAssignments() {
        server.then(reply(201, USER));
        assertEquals("a|b", permit.users().sync(withRoles()).user().key());
        assertSent("PUT " + USERS + "/a%7Cb", WITH_ROLES);
    }

    @Test
    void syncTellsWhetherItCreatedTheUser() {
        server.then(reply(201, USER), reply(200, USER));
        assertTrue(permit.users().sync(user("a|b")).created());
        assertFalse(permit.users().sync(user("a|b")).created());
    }

    @Test
    void syncResultPrintsTheUserAndWhetherItIsNew() {
        server.then(reply(201, USER));
        UserSyncResult result = permit.users().sync(user("a|b"));
        assertEquals("UserSyncResult[user=" + result.user() + ", created=true]", result.toString());
    }

    @Test
    void syncThroughThePdpTellsWhetherItCreatedTheUser() {
        server.then(reply(201, USER), reply(200, USER));
        try (Permit client = viaPdp()) {
            assertTrue(client.users().sync(user("a|b")).created());
            assertFalse(client.users().sync(user("a|b")).created());
        }
        assertRequest(0, "PUT /facts/users/a%7Cb", "{\"key\":\"a|b\"}");
        assertRequest(1, "PUT /facts/users/a%7Cb", "{\"key\":\"a|b\"}");
    }

    @Test
    void syncTakesTheKeyOfTheUserAndNotOfAnAttribute() {
        server.then(reply(200, USER));
        permit.users().sync(UserCreate.builder("a b").attributes(Map.of("key", "other")).build());
        assertSent(
                "PUT " + USERS + "/a%20b", "{\"attributes\":{\"key\":\"other\"},\"key\":\"a b\"}");
    }

    @Test
    void syncTakesTheDeepestAttributes() {
        server.then(reply(200, USER));
        Map<String, Object> attributes = Map.of();
        for (int i = 0; i < 200; i++) attributes = Map.of("a", attributes);
        permit.users().sync(UserCreate.builder("a|b").attributes(attributes).build());
        assertEquals(1, server.requests().size());
    }

    @Test
    void syncRefusesAKeyThatAPathCannotHold() {
        assertThrows(IllegalArgumentException.class, () -> permit.users().sync(user("a/b")));
        assertEquals(0, server.requests().size());
    }

    @Test
    void syncsAgainAfterAConcurrentSync() {
        server.then(reply(409, CONFLICT), reply(200, USER));
        assertEquals("a|b", permit.users().sync(user("a|b")).user().key());
        assertEquals(2, server.requests().size());
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.users().delete("a|b");
        assertSent("DELETE " + USERS + "/a%7Cb", "");
    }

    @Test
    void assignsARole() {
        server.then(reply(201, ASSIGNMENT));
        UserRoleCreate role = UserRoleCreate.builder("admin").tenant("acme").build();
        assertEquals("admin", permit.users().assignRole("a|b", role).role());
        assertSent("POST " + USERS + "/a%7Cb/roles", "{\"role\":\"admin\",\"tenant\":\"acme\"}");
    }

    @Test
    void assignsARoleAgainAfterAnUnclearFailure() {
        UserRoleCreate role = UserRoleCreate.builder("admin").tenant("acme").build();
        assertSentAgain(ASSIGNMENT, () -> permit.users().assignRole("a|b", role));
    }

    /** The API answers 409 the second time, so the caller would see a conflict with itself. */
    @Test
    void addsAUserToATenantOnlyOnce() {
        UserRoleCreate member =
                UserRoleCreate.builder("__role_tenant_association").tenant("acme").build();
        assertSentOnce(() -> permit.users().assignRole("a|b", member));
    }

    @Test
    void unassignsARole() {
        server.then(reply(204, ""));
        permit.users().unassignRole("a|b", UserRoleRemove.builder("admin", "acme").build());
        assertSent("DELETE " + USERS + "/a%7Cb/roles", "{\"role\":\"admin\",\"tenant\":\"acme\"}");
    }

    @Test
    void getsAssignedRoles() {
        server.then(reply(200, "[" + ASSIGNMENT + "]"), reply(200, "[]"));
        List<String> roles =
                permit.users().getAssignedRoles("a|b").stream()
                        .map(RoleAssignmentRead::role)
                        .toList();
        assertEquals(List.of("admin"), roles);
        assertRequest(0, "GET " + ASSIGNMENTS + "?user=a%7Cb&page=1&per_page=1000", "");
        assertRequest(1, "GET " + ASSIGNMENTS + "?user=a%7Cb&page=2&per_page=1000", "");
    }

    @Test
    void getsAssignedRolesInATenant() {
        assertEquals(0, permit.users().getAssignedRoles("a|b", "acme").stream().count());
        assertSent("GET " + ASSIGNMENTS + "?user=a%7Cb&tenant=acme&page=1&per_page=1000", "");
    }

    /** Without its filter, the list would hold the roles of every user. */
    @Test
    @SuppressWarnings("NullAway") // A caller without null checks can pass null.
    void neverGetsTheRolesOfAllUsers() {
        assertThrows(NullPointerException.class, () -> permit.users().getAssignedRoles(null));
        assertThrows(
                NullPointerException.class, () -> permit.users().getAssignedRoles("a|b", null));
        assertEquals(0, server.requests().size());
    }

    @Test
    void refusesABlankUserOrTenantBeforeItSends() {
        UsersService users = permit.users();
        assertThrows(IllegalArgumentException.class, () -> users.getAssignedRoles(""));
        assertThrows(IllegalArgumentException.class, () -> users.getAssignedRoles(" ", "acme"));
        assertThrows(IllegalArgumentException.class, () -> users.getAssignedRoles("a|b", ""));
        assertEquals(0, server.requests().size());
    }

    @Test
    void createsInBulk() {
        server.then(reply(200, "{}"));
        permit.users().bulkCreate(List.of(withRoles(), user("c")));
        assertSent("POST " + BULK, "{\"operations\":[" + WITH_ROLES + ",{\"key\":\"c\"}]}");
    }

    @Test
    void replacesInBulk() {
        server.then(reply(200, "{}"));
        permit.users().bulkReplace(List.of(withRoles(), user("c")));
        assertSent("PUT " + BULK, "{\"operations\":[" + WITH_ROLES + ",{\"key\":\"c\"}]}");
    }

    @Test
    void deletesInBulk() {
        server.then(reply(200, "{}"));
        permit.users().bulkDelete(List.of("a|b", "c"));
        assertSent("DELETE " + BULK, "{\"idents\":[\"a|b\",\"c\"]}");
    }

    @Test
    void reportsThatOneUserFailsABulkCall() {
        server.then(
                reply(409, CONFLICT),
                reply(404, "{\"error_code\": \"NOT_FOUND\", \"message\": \"No role admin\"}"));
        List<UserCreate> users = List.of(withRoles(), user("c"));
        assertThrows(ConflictException.class, () -> permit.users().bulkCreate(users));
        assertThrows(NotFoundException.class, () -> permit.users().bulkReplace(users));
        assertEquals(2, server.requests().size());
    }

    @Test
    void reportsThatTheApiRefusesEmptyBulkCalls() {
        StubServer.Handler refusal = reply(400, "{\"detail\": \"No operations requested\"}");
        server.then(refusal, refusal, refusal);
        UsersService users = permit.users();
        assertRefused(() -> users.bulkCreate(List.of()));
        assertRefused(() -> users.bulkReplace(List.of()));
        assertRefused(() -> users.bulkDelete(List.of()));
        assertRequest(0, "POST " + BULK, "{\"operations\":[]}");
        assertRequest(1, "PUT " + BULK, "{\"operations\":[]}");
        assertRequest(2, "DELETE " + BULK, "{\"idents\":[]}");
    }

    private static void assertRefused(Runnable call) {
        assertEquals(400, assertThrows(PermitApiException.class, call::run).status());
    }

    @Test
    void waitsThroughThePdp() {
        server.then(
                reply(200, USER),
                reply(200, USER),
                reply(200, USER),
                reply(200, ASSIGNMENT),
                reply(204, ""),
                reply(200, "{}"));
        try (Permit client = viaPdp()) {
            UsersService users = client.users();
            UsersService waiting = users.waitForSync(Duration.ofSeconds(5));
            waiting.create(user("c"));
            waiting.update("a|b", UserUpdate.builder().build());
            waiting.sync(user("a|b"));
            waiting.assignRole("a|b", UserRoleCreate.builder("admin").tenant("acme").build());
            users.waitForSync(Duration.ofSeconds(2), SyncPolicy.FAIL)
                    .unassignRole("a|b", UserRoleRemove.builder("admin", "acme").build());
            users.bulkDelete(List.of("c"));
            assertThrows(IllegalStateException.class, () -> waiting.get("a|b"));
            assertThrows(IllegalStateException.class, () -> waiting.bulkCreate(List.of(user("c"))));
        }
        List<StubServer.Request> requests = server.requests();
        assertEquals(6, requests.size());
        assertRequest(0, "POST /facts/users", "{\"key\":\"c\"}");
        assertRequest(1, "PATCH /facts/users/a%7Cb", "{}");
        assertRequest(2, "PUT /facts/users/a%7Cb", "{\"key\":\"a|b\"}");
        String role = "{\"role\":\"admin\",\"tenant\":\"acme\"}";
        assertRequest(3, "POST /facts/users/a%7Cb/roles", role);
        assertRequest(4, "DELETE /facts/users/a%7Cb/roles", role);
        for (StubServer.Request request : requests.subList(0, 4)) {
            assertEquals("5", request.headers().get("X-Wait-Timeout"));
        }
        assertEquals("2", requests.get(4).headers().get("X-Wait-Timeout"));
        assertEquals("fail", requests.get(4).headers().get("X-Timeout-Policy"));
        assertRequest(5, "DELETE /facts/bulk/users", "{\"idents\":[\"c\"]}");
        assertNull(requests.get(5).headers().get("X-Wait-Timeout"));
    }

    @Test
    void getsAssignedRolesFromTheApiEvenWithFactsThroughThePdp() throws Exception {
        try (StubServer pdp = new StubServer(reply(500, ""));
                Permit client =
                        Permit.builder()
                                .apiKey("canary-canary-canary")
                                .apiUrl(server.url())
                                .pdpUrl(pdp.url())
                                .factsViaPdp(true)
                                .scope("p", "e")
                                .build()) {
            UsersService waiting = client.users().waitForSync(Duration.ofSeconds(5));
            assertEquals(0, client.users().getAssignedRoles("a").stream().count());
            assertEquals(0, waiting.getAssignedRoles("a").stream().count());
            assertEquals(0, pdp.requests().size());
        }
        String line = "GET " + ASSIGNMENTS + "?user=a&page=1&per_page=1000";
        assertRequest(0, line, "");
        assertRequest(1, line, "");
        assertNull(server.requests().get(1).headers().get("X-Wait-Timeout"));
    }

    @Test
    void refusesToSyncThroughThePdpInAnotherScope() {
        try (Permit client = viaPdp()) {
            UsersService users = client.withScope("p2", "e2").users();
            assertThrows(IllegalStateException.class, () -> users.sync(user("a")));
        }
        assertEquals(0, server.requests().size());
    }

    @Test
    void getsAssignedRolesInAnotherScopeWithFactsThroughThePdp() {
        try (Permit client =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .factsViaPdp(true)
                        .build()) {
            UsersService users = client.withScope("p2", "e2").users();
            assertEquals(0, users.getAssignedRoles("a").stream().count());
            assertThrows(IllegalStateException.class, () -> users.get("a"));
        }
        assertSent("GET /v2/facts/p2/e2/role_assignments?user=a&page=1&per_page=1000", "");
    }

    private Permit viaPdp() {
        return Permit.builder()
                .apiKey("canary-canary-canary")
                .pdpUrl(server.url())
                .factsViaPdp(true)
                .build();
    }
}
