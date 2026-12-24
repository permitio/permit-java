package example;

import io.permit.client.Permit;
import io.permit.client.RoleAssignmentListOptions;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.RoleAssignmentRemove;

import java.util.List;

/**
 * Gives a user one role in a tenant and another on one document, and takes the first away. The
 * environment has the tenant role {@code viewer}, and the role {@code reviewer} of the resource
 * {@code document}.
 */
public final class RoleAssignmentsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var inTenant =
                    RoleAssignmentCreate.builder("viewer", "bob").tenant("engineering").build();
            var onReport =
                    RoleAssignmentCreate.builder("reviewer", "bob")
                            .tenant("engineering")
                            .resourceInstance("document:report-7")
                            .build();
            permit.roleAssignments().bulkAssign(List.of(inTenant, onReport));

            permit.roleAssignments()
                    .unassign(RoleAssignmentRemove.builder("viewer", "bob", "engineering").build());

            var ofBob = RoleAssignmentListOptions.builder().users(List.of("bob")).build();
            for (RoleAssignmentRead held : permit.roleAssignments().all(ofBob)) {
                System.out.println("bob is " + held.role() + " of " + held.resourceInstance());
            }

            // Output:
            // bob is reviewer of document:report-7
        }
    }
}
