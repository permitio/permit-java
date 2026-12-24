package example;

import io.permit.client.Permit;
import io.permit.client.UserSyncResult;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRoleCreate;

/**
 * Saves a user when they log in, and gives them a role in a tenant. The environment has the tenant
 * {@code engineering} and the role {@code viewer}.
 */
public final class UsersExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            // Creates the user, or updates the one with this key.
            UserSyncResult saved =
                    permit.users()
                            .sync(UserCreate.builder("carol").email("carol@example.com").build());
            System.out.println(saved.created() ? "carol is new" : "carol is back");

            permit.users()
                    .assignRole(
                            "carol",
                            UserRoleCreate.builder("viewer").tenant("engineering").build());
            for (RoleAssignmentRead held : permit.users().getAssignedRoles("carol")) {
                System.out.println(held.role() + " in " + held.tenant());
            }

            // Output:
            // carol is new
            // viewer in engineering
        }
    }
}
