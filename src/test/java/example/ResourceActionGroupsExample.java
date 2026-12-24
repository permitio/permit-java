package example;

import io.permit.client.Permit;
import io.permit.client.model.ResourceActionGroupCreate;
import io.permit.client.model.ResourceActionGroupRead;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleRead;

import java.util.List;

/**
 * Groups two actions of a resource, and gives a role both with one permission. The environment has
 * the resource {@code document} with the actions {@code read} and {@code write}.
 */
public final class ResourceActionGroupsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceActionGroupRead manage =
                    permit.resourceActionGroups()
                            .create(
                                    "document",
                                    ResourceActionGroupCreate.builder("manage", "Manage")
                                            .actions(List.of("read", "write"))
                                            .build());
            System.out.println(manage.key() + " stands for " + manage.actions());

            RoleRead manager =
                    permit.roles()
                            .create(
                                    RoleCreate.builder("manager", "Manager")
                                            .permissions(List.of("document:manage"))
                                            .build());
            System.out.println(manager.key() + " has " + manager.permissions());

            // Output:
            // manage stands for [read, write]
            // manager has [document:manage]
        }
    }
}
