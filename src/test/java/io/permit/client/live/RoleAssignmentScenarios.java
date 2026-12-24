package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.ListOptions;
import io.permit.client.NotFoundException;
import io.permit.client.RoleAssignmentListOptions;
import io.permit.client.model.MissingUserPolicy;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleAssignmentDetailedRead;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.RoleAssignmentRemove;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

class RoleAssignmentScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();
    private static final RoleAssignmentCreate IN_TENANT =
            RoleAssignmentCreate.builder("ra-role", "ra-user").tenant("ra-tenant").build();
    private static final RoleAssignmentCreate ON_INSTANCE =
            RoleAssignmentCreate.builder("ra-viewer", "ra-user")
                    .tenant("ra-tenant")
                    .resourceInstance("ra-doc:one")
                    .build();
    private static final List<RoleAssignmentRemove> REMOVED =
            List.of(
                    RoleAssignmentRemove.builder("ra-role", "ra-user", "ra-tenant").build(),
                    RoleAssignmentRemove.builder("ra-viewer", "ra-user", "ra-tenant")
                            .resourceInstance("ra-doc:one")
                            .build());
    private static final Set<String> BOTH = Set.of("ra-role", "ra-viewer");

    @Test
    void roleAssignments() {
        LiveData.createResource("ra-doc", "read");
        LiveData.createResourceRole("ra-doc", "ra-viewer", "read");
        LiveData.createRole("ra-role");
        LiveData.createTenant("ra-tenant");
        LiveData.createUser("ra-user");
        LiveData.createInstance("ra-doc", "one", "ra-tenant");
        var assignments = LIVE.permit.roleAssignments();
        awaitRoles(Set.of());

        RoleAssignmentRead created = assignments.assign(IN_TENANT);
        assertEquals("ra-tenant", created.tenant());
        // The same assignment again is no error.
        assertEquals(created.id(), assignments.assign(IN_TENANT).id());
        assignments.assign(ON_INSTANCE);
        awaitRoles(BOTH);
        assertEquals(
                BOTH,
                assignments.all(mine().page(ONE_ON_A_PAGE).build()).stream()
                        .map(RoleAssignmentRead::role)
                        .collect(Collectors.toSet()));
        assertEquals(
                BOTH,
                assignments.allDetailed(mine().page(ONE_ON_A_PAGE).build()).stream()
                        .map(assignment -> assignment.role().key())
                        .collect(Collectors.toSet()));
        List<RoleAssignmentDetailedRead> onInstance =
                assignments.listDetailed(mine().resource("ra-doc").build()).items();
        assertEquals(1, onInstance.size());
        assertEquals("ra-viewer", onInstance.get(0).role().key());
        assertEquals("ra-user", onInstance.get(0).user().key());

        for (RoleAssignmentRemove removed : REMOVED) assignments.unassign(removed);
        assertThrows(NotFoundException.class, () -> assignments.unassign(REMOVED.get(0)));
        awaitRoles(Set.of());

        assertEquals(
                2, assignments.bulkAssign(List.of(IN_TENANT, ON_INSTANCE)).assignmentsCreated());
        awaitRoles(BOTH);
        assertEquals(2, assignments.bulkUnassign(REMOVED).assignmentsRemoved());
        awaitRoles(Set.of());
    }

    @Test
    void bulkAssignCreatesAMissingUser() {
        LiveData.createRole("miss-role");
        LiveData.createTenant("miss-tenant");
        var assignment =
                RoleAssignmentCreate.builder("miss-role", "miss-user")
                        .tenant("miss-tenant")
                        .build();
        var assignments = LIVE.permit.roleAssignments();
        assertThrows(NotFoundException.class, () -> assignments.bulkAssign(List.of(assignment)));
        var report = assignments.bulkAssign(List.of(assignment), MissingUserPolicy.CREATE);
        assertEquals(1, report.assignmentsCreated());
        assertEquals("miss-user", LIVE.permit.users().get("miss-user").key());
    }

    private static RoleAssignmentListOptions.Builder mine() {
        return RoleAssignmentListOptions.builder().users(List.of("ra-user"));
    }

    private static void awaitRoles(Set<String> roles) {
        LIVE.await(
                "the roles " + roles,
                () ->
                        LIVE.permit.roleAssignments().list(mine().build()).items().stream()
                                .map(RoleAssignmentRead::role)
                                .collect(Collectors.toSet()),
                roles::equals);
    }
}
