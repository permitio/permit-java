package example;

import io.permit.client.ConflictException;
import io.permit.client.GroupListOptions;
import io.permit.client.Permit;
import io.permit.client.model.GroupAddRole;
import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.GroupCreate;
import io.permit.client.model.GroupRead;

/**
 * Creates a group whose members can review one document. The environment has the role {@code
 * reviewer} of the resource {@code document}, and the document {@code report-7}.
 */
public final class GroupsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            try {
                permit.groups().create(GroupCreate.builder("support", "engineering").build());
            } catch (ConflictException e) {
                System.out.println("There is already a group support");
            }

            permit.groups()
                    .assignRoleToGroup(
                            "support",
                            GroupAddRole.builder("reviewer", "report-7", "document", "engineering")
                                    .build());
            permit.groups()
                    .assignUserToGroup(
                            "bob", "support", GroupAssignUser.builder("engineering").build());

            var inTenant = GroupListOptions.builder().tenant("engineering").build();
            for (GroupRead group : permit.groups().all(inTenant)) {
                System.out.println(group.groupInstanceKey() + " in " + group.groupTenant());
            }

            // Output:
            // support in engineering
        }
    }
}
