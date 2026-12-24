package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.RelationshipTupleDelete;
import io.permit.client.model.RoleAssignmentRemove;
import io.permit.client.model.UserRoleRemove;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** What a delete does if the first request has no clear result and the second one gets a 404. */
class DeletesTest extends RoleServiceTestBase {
    private static Arguments call(String name, Consumer<Permit> call) {
        return Arguments.of(name, call);
    }

    private static Stream<Arguments> namedInThePath() {
        return Stream.of(
                call("delete_api_key", p -> p.apiKeys().delete("a")),
                call("delete_condition_set", p -> p.conditionSets().delete("a")),
                call("delete_elements_config", p -> p.elementsConfigs().delete("a")),
                call("delete_environment", p -> p.environments().delete("p", "a")),
                call("delete_group", p -> p.groups().delete("a")),
                call("delete_policy_guard_scope", p -> p.policyGuards().deleteScope("a")),
                call("delete_project", p -> p.projects().delete("a")),
                call("delete_proxy_config", p -> p.proxyConfigs().delete("a")),
                call("delete_resource", p -> p.resources().delete("a")),
                call("delete_resource_action", p -> p.resourceActions().delete("r", "a")),
                call(
                        "delete_resource_action_group",
                        p -> p.resourceActionGroups().delete("r", "a")),
                call("delete_resource_attribute", p -> p.resourceAttributes().delete("r", "a")),
                call("delete_resource_instance", p -> p.resourceInstances().delete("r:a")),
                call("delete_resource_relation", p -> p.resourceRelations().delete("r", "a")),
                call("delete_resource_role", p -> p.resourceRoles().delete("r", "a")),
                call("delete_role", p -> p.roles().delete("a")),
                call("delete_tenant", p -> p.tenants().delete("a")),
                call("delete_tenant_user", p -> p.tenants().removeUser("t", "a")),
                call("delete_user", p -> p.users().delete("a")),
                call("delete_user_attribute", p -> p.userAttributes().delete("a")),
                call("delete_user_invite", p -> p.userInvites().delete("a")));
    }

    private static Stream<Arguments> namedInTheBody() {
        return Stream.of(
                call(
                        "remove_user_from_group",
                        p ->
                                p.groups()
                                        .removeUserFromGroup(
                                                "a", "g", GroupAssignUser.builder("acme").build())),
                call(
                        "unassign_role",
                        p ->
                                p.roleAssignments()
                                        .unassign(
                                                RoleAssignmentRemove.builder("admin", "a", "acme")
                                                        .build())),
                call(
                        "unassign_role_from_user",
                        p ->
                                p.users()
                                        .unassignRole(
                                                "a",
                                                UserRoleRemove.builder("admin", "acme").build())),
                call(
                        "delete_relationship_tuple",
                        p ->
                                p.relationshipTuples()
                                        .delete(
                                                RelationshipTupleDelete.builder("r:o", "in", "r:s")
                                                        .build())),
                call("bulk_delete_users", p -> p.users().bulkDelete(List.of("a"))),
                call(
                        "remove_permissions_from_role",
                        p -> p.roles().removePermissions("a", List.of("doc:read"))));
    }

    private void unclearThenGone() {
        String gone = "{\"error_code\": \"NOT_FOUND\", \"message\": \"No such object\"}";
        server.then(reply(503, ""), reply(404, gone));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("namedInThePath")
    void succeedsIfThePathNamesTheObject(String operation, Consumer<Permit> call) {
        unclearThenGone();
        call.accept(permit);
        assertEquals(2, server.requests().size());
        assertTrue(server.requests().get(1).line().startsWith("DELETE "));
    }

    /** The API gives no error code for a user that is not in the tenant. */
    @Test
    void removeUserSucceedsIfTheUserIsNoLongerInTheTenant() {
        String gone = "{\"detail\": \"No such user found under tenant 't', user: 'a'\"}";
        server.then(reply(503, ""), reply(404, gone));
        permit.tenants().removeUser("t", "a");
        assertEquals(2, server.requests().size());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("namedInTheBody")
    void throwsIfTheBodyNamesTheObject(String operation, Consumer<Permit> call) {
        unclearThenGone();
        NotFoundException failure =
                assertThrows(NotFoundException.class, () -> call.accept(permit));
        assertEquals(operation, failure.operation());
        assertEquals(2, server.requests().size());
    }
}
