package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleCreateBulk;
import io.permit.client.model.RoleCreateBulkOperationResult;
import io.permit.client.model.RoleUpdate;

import org.junit.jupiter.api.Test;

import java.util.List;

class RolesServiceTest extends RoleServiceTestBase {
    private static final String ROLE =
            "{\"key\": \"editor\", \"name\": \"Editor\", " + COMMON + "}";

    @Test
    void listsAPageOfRoles() {
        server.then(
                reply(200, "{\"data\": [" + ROLE + "], \"total_count\": 7, \"page_count\": 4}"));
        RoleListOptions options =
                RoleListOptions.builder()
                        .search("a&b")
                        .includeTotalCount(true)
                        .page(ListOptions.builder().page(2).perPage(2).build())
                        .build();
        Page<?> page = permit.roles().list(options);
        assertEquals(1, page.items().size());
        assertEquals(7, page.totalCount());
        assertSent(
                "GET /v2/schema/p/e/roles?search=a%26b&include_total_count=true&page=2&per_page=2",
                "");
    }

    @Test
    void readsAllRoles() {
        server.then(reply(200, "[" + ROLE + "]"));
        RoleListOptions options =
                RoleListOptions.builder().search("ed").attributeEquals("tier name", "a&b").build();
        assertEquals(
                List.of("editor"),
                permit.roles().all(options).stream().map(role -> role.key()).toList());
        String query = "?search=ed&attr_tier%20name=a%26b";
        assertRequest(0, "GET /v2/schema/p/e/roles" + query + "&page=1&per_page=100", "");
        assertRequest(1, "GET /v2/schema/p/e/roles" + query + "&page=2&per_page=100", "");
    }

    @Test
    void getsARole() {
        server.then(reply(200, ROLE));
        assertEquals("editor", permit.roles().get("a b").key());
        assertSent("GET /v2/schema/p/e/roles/a%20b", "");
    }

    @Test
    void createsARole() {
        server.then(reply(200, ROLE));
        RoleCreate role =
                RoleCreate.builder("editor", "Editor")
                        .permissions(List.of("document:read"))
                        .build();
        assertEquals("editor", permit.roles().create(role).key());
        assertSent(
                "POST /v2/schema/p/e/roles",
                "{\"key\":\"editor\",\"name\":\"Editor\",\"permissions\":[\"document:read\"]}");
    }

    @Test
    void updatesARole() {
        server.then(reply(200, ROLE));
        RoleUpdate update = RoleUpdate.builder().name("Editor").build();
        assertEquals("Editor", permit.roles().update("a b", update).name());
        assertSent("PATCH /v2/schema/p/e/roles/a%20b", "{\"name\":\"Editor\"}");
    }

    @Test
    void deletesARole() {
        server.then(reply(204, ""));
        permit.roles().delete("a b");
        assertSent("DELETE /v2/schema/p/e/roles/a%20b", "");
    }

    @Test
    void readsTheAncestorsOfARole() {
        server.then(reply(200, "{\"roles\": [" + ROLE + "]}"));
        assertEquals("editor", permit.roles().ancestors("a b").get(0).key());
        assertSent("GET /v2/schema/p/e/roles/a%20b/ancestors", "");
    }

    @Test
    void readsTheDescendantsOfARole() {
        server.then(reply(200, "{\"roles\": [" + ROLE + "]}"));
        assertEquals("editor", permit.roles().descendants("a b").get(0).key());
        assertSent("GET /v2/schema/p/e/roles/a%20b/descendants", "");
    }

    @Test
    void assignsPermissions() {
        server.then(reply(200, ROLE));
        List<String> permissions = List.of("document:read");
        assertEquals("editor", permit.roles().assignPermissions("a b", permissions).key());
        assertSent(
                "POST /v2/schema/p/e/roles/a%20b/permissions",
                "{\"permissions\":[\"document:read\"]}");
    }

    @Test
    void removesPermissions() {
        server.then(reply(200, ROLE));
        List<String> permissions = List.of("document:read");
        assertEquals("editor", permit.roles().removePermissions("a b", permissions).key());
        assertSent(
                "DELETE /v2/schema/p/e/roles/a%20b/permissions",
                "{\"permissions\":[\"document:read\"]}");
    }

    @Test
    void createsOrReplacesRolesInBulk() {
        server.then(reply(200, "{\"created\": [\"document#editor\"], \"updated\": [\"admin\"]}"));
        List<RoleCreateBulk> roles =
                List.of(
                        RoleCreateBulk.builder("editor", "Editor").resource("document").build(),
                        RoleCreateBulk.builder("admin", "Admin").build());
        RoleCreateBulkOperationResult result = permit.roles().bulkReplace(roles);
        assertEquals(List.of("document#editor"), result.created());
        assertEquals(List.of("admin"), result.updated());
        assertSent(
                "PUT /v2/schema/p/e/bulk/roles",
                "{\"operations\":[{\"key\":\"editor\",\"name\":\"Editor\",\"resource\":\"document\"},"
                    + "{\"key\":\"admin\",\"name\":\"Admin\"}]}");
    }

    @Test
    void addsPermissionsOnceIfTheServerCanStillBeAtWork() {
        assertSentOnce(() -> permit.roles().assignPermissions("a", List.of("doc:read")));
    }
}
