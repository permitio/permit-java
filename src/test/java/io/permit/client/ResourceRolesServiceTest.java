package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.DerivedRoleBlockEdit;
import io.permit.client.model.DerivedRoleRuleCreate;
import io.permit.client.model.DerivedRoleRuleDelete;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.ResourceRoleUpdate;
import io.permit.client.model.RoleDerivationSettings;

import org.junit.jupiter.api.Test;

import java.util.List;

class ResourceRolesServiceTest extends RoleServiceTestBase {
    private static final String ROLE =
            "{\"key\": \"viewer\", \"name\": \"Viewer\", \"resource_id\": \"2\","
                    + " \"resource\": \"document\", "
                    + COMMON
                    + "}";
    private static final String ROLES = "/v2/schema/p/e/resources/a%20b/roles";
    private static final String RULE =
            "{\"linked_by_relation\":\"parent\",\"on_resource\":\"folder\",\"role\":\"owner\"}";

    @Test
    void listsAPageOfRoles() {
        server.then(reply(200, "[" + ROLE + "]"));
        ListOptions options = ListOptions.builder().page(2).perPage(2).build();
        assertEquals("viewer", permit.resourceRoles().list("a b", options).items().get(0).key());
        assertSent("GET " + ROLES + "?page=2&per_page=2", "");
    }

    @Test
    void readsAllRoles() {
        server.then(reply(200, "[" + ROLE + "]"));
        ListOptions options = ListOptions.builder().build();
        assertEquals(1, permit.resourceRoles().all("a b", options).stream().count());
        assertRequest(0, "GET " + ROLES + "?page=1&per_page=100", "");
        assertRequest(1, "GET " + ROLES + "?page=2&per_page=100", "");
    }

    @Test
    void getsARole() {
        server.then(reply(200, ROLE));
        assertEquals("viewer", permit.resourceRoles().get("a b", "c d").key());
        assertSent("GET " + ROLES + "/c%20d", "");
    }

    @Test
    void createsARole() {
        server.then(reply(200, ROLE));
        ResourceRoleCreate role = ResourceRoleCreate.builder("viewer", "Viewer").build();
        assertEquals("viewer", permit.resourceRoles().create("a b", role).key());
        assertSent("POST " + ROLES, "{\"key\":\"viewer\",\"name\":\"Viewer\"}");
    }

    @Test
    void updatesARole() {
        server.then(reply(200, ROLE));
        ResourceRoleUpdate update = ResourceRoleUpdate.builder().name("Viewer").build();
        assertEquals("Viewer", permit.resourceRoles().update("a b", "c d", update).name());
        assertSent("PATCH " + ROLES + "/c%20d", "{\"name\":\"Viewer\"}");
    }

    @Test
    void deletesARole() {
        server.then(reply(204, ""));
        permit.resourceRoles().delete("a b", "c d");
        assertSent("DELETE " + ROLES + "/c%20d", "");
    }

    @Test
    void readsTheAncestorsOfARole() {
        server.then(reply(200, "{\"roles\": [" + ROLE + "]}"));
        assertEquals("viewer", permit.resourceRoles().ancestors("a b", "c d").get(0).key());
        assertSent("GET " + ROLES + "/c%20d/ancestors", "");
    }

    @Test
    void readsTheDescendantsOfARole() {
        server.then(reply(200, "{\"roles\": [" + ROLE + "]}"));
        assertEquals("viewer", permit.resourceRoles().descendants("a b", "c d").get(0).key());
        assertSent("GET " + ROLES + "/c%20d/descendants", "");
    }

    @Test
    void assignsPermissions() {
        server.then(reply(200, ROLE));
        List<String> permissions = List.of("read");
        assertEquals(
                "viewer",
                permit.resourceRoles().assignPermissions("a b", "c d", permissions).key());
        assertSent("POST " + ROLES + "/c%20d/permissions", "{\"permissions\":[\"read\"]}");
    }

    @Test
    void removesPermissions() {
        server.then(reply(200, ROLE));
        List<String> permissions = List.of("read");
        assertEquals(
                "viewer",
                permit.resourceRoles().removePermissions("a b", "c d", permissions).key());
        assertSent("DELETE " + ROLES + "/c%20d/permissions", "{\"permissions\":[\"read\"]}");
    }

    @Test
    void createsARoleDerivation() {
        server.then(
                reply(
                        200,
                        """
                        {"role": "owner", "on_resource": "folder", "linked_by_relation": "parent",
                         "role_id": "1", "resource_id": "2", "relation_id": "3"}
                        """));
        DerivedRoleRuleCreate rule =
                DerivedRoleRuleCreate.builder("owner", "folder", "parent").build();
        assertEquals(
                "3", permit.resourceRoles().createRoleDerivation("a b", "c d", rule).relationId());
        assertSent("POST " + ROLES + "/c%20d/implicit_grants", RULE);
    }

    @Test
    void updatesARoleWithARestrictedDerivation() {
        server.then(reply(200, ROLE));
        DerivedRoleRuleCreate rule =
                DerivedRoleRuleCreate.builder("owner", "folder", "parent")
                        .settings(
                                RoleDerivationSettings.builder()
                                        .noDirectRolesOnObject(true)
                                        .build())
                        .build();
        DerivedRoleBlockEdit rules =
                DerivedRoleBlockEdit.builder().usersWithRole(List.of(rule)).build();
        ResourceRoleUpdate update = ResourceRoleUpdate.builder().grantedTo(rules).build();
        permit.resourceRoles().update("a b", "c d", update);
        assertSent(
                "PATCH " + ROLES + "/c%20d",
                "{\"granted_to\":{\"users_with_role\":[{\"linked_by_relation\":\"parent\","
                        + "\"on_resource\":\"folder\",\"role\":\"owner\","
                        + "\"when\":{\"no_direct_roles_on_object\":true}}]}}");
    }

    @Test
    void deletesARoleDerivation() {
        server.then(reply(204, ""));
        DerivedRoleRuleDelete rule =
                DerivedRoleRuleDelete.builder("owner", "folder", "parent").build();
        permit.resourceRoles().deleteRoleDerivation("a b", "c d", rule);
        assertSent("DELETE " + ROLES + "/c%20d/implicit_grants", RULE);
    }

    @Test
    void updatesTheConditionsOfRoleDerivationsWithPut() {
        server.then(reply(200, "{\"no_direct_roles_on_object\": true}"));
        RoleDerivationSettings settings =
                RoleDerivationSettings.builder().noDirectRolesOnObject(true).build();
        assertTrue(
                permit.resourceRoles()
                        .updateRoleDerivationConditions("a b", "c d", settings)
                        .noDirectRolesOnObject());
        assertSent(
                "PUT " + ROLES + "/c%20d/implicit_grants/conditions",
                "{\"no_direct_roles_on_object\":true}");
    }

    @Test
    void addsPermissionsOnceIfTheServerCanStillBeAtWork() {
        assertSentOnce(() -> permit.resourceRoles().assignPermissions("r", "a", List.of("read")));
    }
}
