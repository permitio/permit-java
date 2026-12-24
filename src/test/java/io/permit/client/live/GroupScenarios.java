package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.GroupListOptions;
import io.permit.client.ListOptions;
import io.permit.client.model.GroupAddRole;
import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.GroupAssignment;
import io.permit.client.model.GroupCreate;
import io.permit.client.model.GroupRead;
import io.permit.client.model.GroupRoleRead;
import io.permit.client.model.GroupUserRead;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

class GroupScenarios {
    private static final ListOptions ANY = ListOptions.builder().build();
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void members() {
        LiveData.createTenant("group-tenant");
        LiveData.createTenant("group-other-tenant");
        for (String user : List.of("group-ann", "group-bob")) LiveData.createUser(user);
        create("group-support", "group-tenant");
        create("group-other", "group-other-tenant");
        var groups = LIVE.permit.groups();

        GroupRead group = groups.get("group-support");
        assertEquals("group-tenant", group.groupTenant());
        var filter = GroupListOptions.builder().tenant("group-tenant").build();
        assertEquals(List.of(group), groups.list(filter).items());
        assertEquals(List.of(group), groups.all(filter).stream().toList());

        var inTenant = GroupAssignUser.builder("group-tenant").build();
        groups.assignUserToGroup("group-ann", "group-support", inTenant);
        groups.assignUserToGroup("group-bob", "group-support", inTenant);
        assertEquals(1, groups.listUsers("group-support", ONE_ON_A_PAGE).items().size());
        assertEquals(Set.of("group-ann", "group-bob"), users());
        groups.removeUserFromGroup("group-ann", "group-support", inTenant);
        LIVE.await("the removal", GroupScenarios::users, Set.of("group-bob")::equals);

        groups.delete("group-support");
        LIVE.awaitGone("group-support", () -> groups.get("group-support"));
    }

    @Test
    void rolesAndNesting() {
        LiveData.createResource("nest-doc", "read");
        LiveData.createResourceRole("nest-doc", "editor", "read");
        LiveData.createTenant("nest-tenant");
        LiveData.createInstance("nest-doc", "budget", "nest-tenant");
        create("nest-parent", "nest-tenant");
        create("nest-child", "nest-tenant");
        var groups = LIVE.permit.groups();

        var role = GroupAddRole.builder("editor", "budget", "nest-doc", "nest-tenant").build();
        assertEquals(
                "nest-parent", groups.assignRoleToGroup("nest-parent", role).groupInstanceKey());
        assertEquals("editor", groups.listRoles("nest-parent", ANY).items().get(0).key());
        assertEquals(
                List.of("nest-doc"),
                groups.allRoles("nest-parent", ONE_ON_A_PAGE).stream()
                        .map(GroupRoleRead::resource)
                        .map(resource -> resource.key())
                        .toList());

        var child = GroupAssignment.builder("nest-child").build();
        groups.joinGroup("nest-parent", child);
        assertEquals(List.of("nest-child"), keys(groups.listChildren("nest-parent", ANY).items()));
        assertEquals(
                List.of("nest-child"),
                keys(groups.allChildren("nest-parent", ONE_ON_A_PAGE).stream().toList()));
        assertEquals(List.of("nest-parent"), keys(groups.listParents("nest-child", ANY).items()));
        assertEquals(
                List.of("nest-parent"),
                keys(groups.allParents("nest-child", ONE_ON_A_PAGE).stream().toList()));

        groups.leaveGroup("nest-parent", child);
        LIVE.await(
                "the end of the nesting",
                () -> groups.listChildren("nest-parent", ANY).items(),
                List::isEmpty);
        groups.removeRoleFromGroup("nest-parent", role);
        LIVE.await(
                "the end of the role",
                () -> groups.listRoles("nest-parent", ANY).items(),
                List::isEmpty);
    }

    private static void create(String key, String tenant) {
        var created = LIVE.permit.groups().create(GroupCreate.builder(key, tenant).build());
        assertEquals(key, created.groupInstanceKey());
        assertEquals(tenant, created.groupTenant());
    }

    private static Set<String> users() {
        return LIVE.permit.groups().allUsers("group-support", ONE_ON_A_PAGE).stream()
                .map(GroupUserRead::key)
                .collect(Collectors.toSet());
    }

    private static List<String> keys(List<GroupRead> groups) {
        return groups.stream().map(GroupRead::groupInstanceKey).toList();
    }
}
