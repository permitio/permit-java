package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ListOptions;
import io.permit.client.UserInviteListOptions;
import io.permit.client.UserListOptions;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeUpdate;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserInviteApprove;
import io.permit.client.model.UserInviteCreate;
import io.permit.client.model.UserInviteRead;
import io.permit.client.model.UserInviteStatus;
import io.permit.client.model.UserInviteUpdate;
import io.permit.client.model.UserRead;
import io.permit.client.model.UserRoleCreate;
import io.permit.client.model.UserRoleRemove;
import io.permit.client.model.UserUpdate;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Users, their attributes and their invites. */
class UserScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void users() {
        LiveData.createTenant("usr-tenant");
        LiveData.createRole("usr-reader");
        LiveData.createRole("usr-writer");
        var users = LIVE.permit.users();
        UserRead created =
                users.create(
                        UserCreate.builder("usr-ada")
                                .email("usr-ada@example.com")
                                .firstName("Ada")
                                .attributes(Map.of("team", "sdk"))
                                .roleAssignments(List.of(role("usr-reader")))
                                .build());
        assertEquals(LIVE.id, created.environmentId());
        assertEquals("sdk", users.get("usr-ada").attributes().get("team"));
        assertEquals(created.id(), users.get(created.id()).id());
        var search =
                UserListOptions.builder().search("usr-ada@example.com").role("usr-reader").build();
        LIVE.await(
                "the user in the list",
                () -> users.list(search).items().stream().map(UserRead::id).toList(),
                List.of(created.id())::equals);

        var update = UserUpdate.builder().clearFirstName().lastName("Lovelace").build();
        UserRead updated = users.update("usr-ada", update);
        assertNull(updated.firstName());
        assertEquals("Lovelace", updated.lastName());
        assertEquals("usr-ada@example.com", updated.email());

        RoleAssignmentRead assigned = users.assignRole("usr-ada", role("usr-writer"));
        assertEquals("usr-tenant", assigned.tenant());
        Set<String> both = Set.of("usr-reader", "usr-writer");
        LIVE.await("both roles", () -> roles(users.getAssignedRoles("usr-ada")), both::equals);
        assertEquals(both, roles(users.getAssignedRoles("usr-ada", "usr-tenant")));
        users.unassignRole("usr-ada", UserRoleRemove.builder("usr-writer", "usr-tenant").build());
        LIVE.await(
                "the end of one role",
                () -> roles(users.getAssignedRoles("usr-ada")),
                Set.of("usr-reader")::equals);

        users.delete("usr-ada");
        LIVE.awaitGone("usr-ada", () -> users.get(created.id()));
    }

    @Test
    void sync() {
        var users = LIVE.permit.users();
        var first =
                users.sync(
                        UserCreate.builder("sync-grace")
                                .firstName("Grace")
                                .attributes(Map.of("team", "sdk"))
                                .build());
        assertTrue(first.created());
        var second =
                users.sync(UserCreate.builder("sync-grace").email("grace@example.com").build());
        assertFalse(second.created());
        assertEquals(first.user().id(), second.user().id());
        // A sync keeps what it leaves out.
        UserRead got = users.get("sync-grace");
        assertEquals("Grace", got.firstName());
        assertEquals("sdk", got.attributes().get("team"));
        assertEquals("grace@example.com", got.email());
    }

    @Test
    void bulk() {
        var users = LIVE.permit.users();
        users.bulkCreate(List.of(named("bulk-user-1", "Ann"), named("bulk-user-2", "Bob")));
        awaitNames(Set.of("Ann", "Bob"));
        users.bulkReplace(List.of(named("bulk-user-1", "Ada"), named("bulk-user-2", "Grace")));
        awaitNames(Set.of("Ada", "Grace"));
        users.bulkDelete(List.of("bulk-user-1", "bulk-user-2"));
        awaitNames(Set.of());
    }

    private static UserCreate named(String key, String firstName) {
        return UserCreate.builder(key).firstName(firstName).build();
    }

    private static void awaitNames(Set<String> names) {
        var options = UserListOptions.builder().search("bulk-user").page(ONE_ON_A_PAGE).build();
        LIVE.await(
                "the names " + names,
                () ->
                        LIVE.permit.users().all(options).stream()
                                .map(UserRead::firstName)
                                .collect(Collectors.toSet()),
                names::equals);
    }

    @Test
    void attributes() {
        var attributes = LIVE.permit.userAttributes();
        var created =
                attributes.create(
                        ResourceAttributeCreate.builder("usr_level", AttributeType.NUMBER).build());
        assertEquals(AttributeType.NUMBER, created.type());
        assertEquals(created.id(), attributes.get("usr_level").id());
        assertEquals(1, attributes.list(ONE_ON_A_PAGE).items().size());
        assertTrue(
                attributes.all(ONE_ON_A_PAGE).stream()
                        .anyMatch(attribute -> attribute.id().equals(created.id())));
        var update = ResourceAttributeUpdate.builder().description("From 1 to 9").build();
        assertEquals("From 1 to 9", attributes.update("usr_level", update).description());
        attributes.delete("usr_level");
        LIVE.awaitGone("usr_level", () -> attributes.get(created.id()));
    }

    @Test
    void invites() {
        LiveData.createTenant("inv-tenant");
        LiveData.createRole("inv-member");
        String role = LIVE.permit.roles().get("inv-member").id();
        String tenant = LIVE.permit.tenants().get("inv-tenant").id();
        var invites = LIVE.permit.userInvites();
        String email = "inv-alice@example.com";
        UserInviteRead created =
                invites.create(
                        UserInviteCreate.builder(email, role, tenant, UserInviteStatus.PENDING)
                                .key(email)
                                .firstName("Alice")
                                .build());
        assertEquals(UserInviteStatus.PENDING, created.status());
        assertEquals(role, created.roleId());
        assertNull(created.lastName());
        assertEquals(email, invites.get(created.id()).key());
        UserInviteRead other =
                invites.create(
                        UserInviteCreate.builder(
                                        "inv-bob@example.com",
                                        role,
                                        tenant,
                                        UserInviteStatus.PENDING)
                                .build());
        assertNull(other.key());

        // No other scenario creates an invite.
        var paged = UserInviteListOptions.builder().page(ONE_ON_A_PAGE).build();
        assertEquals(1, invites.list(paged).items().size());
        assertEquals(
                Set.of(created.id(), other.id()),
                invites.all(paged).stream().map(UserInviteRead::id).collect(Collectors.toSet()));

        var update =
                UserInviteUpdate.builder(email, role, tenant, UserInviteStatus.PENDING)
                        .key(email)
                        .clearFirstName()
                        .lastName("Liddell")
                        .clearResourceInstanceId()
                        .build();
        assertEquals("Liddell", invites.update(created.id(), update).lastName());
        UserRead user =
                invites.approve(
                        created.id(),
                        UserInviteApprove.builder(email, email)
                                .attributes(Map.of("team", "sdk"))
                                .build());
        assertEquals(email, user.key());
        assertEquals("sdk", Objects.requireNonNull(user.attributes()).get("team"));

        invites.delete(other.id());
        LIVE.awaitGone("the invite", () -> invites.get(other.id()));
    }

    private static UserRoleCreate role(String key) {
        return UserRoleCreate.builder(key).tenant("usr-tenant").build();
    }

    private static Set<String> roles(Iterable<RoleAssignmentRead> assignments) {
        Set<String> roles = new HashSet<>();
        for (RoleAssignmentRead assignment : assignments) roles.add(assignment.role());
        return roles;
    }
}
