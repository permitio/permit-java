package example;

import io.permit.client.Permit;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleRead;

import java.util.List;
import java.util.TreeSet;

/**
 * Creates a role that may read documents, and lets it read folders too. The environment has the
 * resources {@code document} and {@code folder} with an action {@code read}.
 */
public final class RolesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            RoleRead auditor =
                    permit.roles()
                            .create(
                                    RoleCreate.builder("auditor", "Auditor")
                                            .permissions(List.of("document:read"))
                                            .build());
            System.out.println(auditor.key() + " has " + auditor.permissions());

            // Adds to the permissions. An update would replace them.
            permit.roles().assignPermissions("auditor", List.of("folder:read"));
            // The API returns them in any order.
            var permissions = new TreeSet<>(permit.roles().get("auditor").permissions());
            System.out.println("Now it has " + permissions);

            // Output:
            // auditor has [document:read]
            // Now it has [document:read, folder:read]
        }
    }
}
