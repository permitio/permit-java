package example;

import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;

/** Creates a tenant for a new customer, and adds its first user. */
public final class TenantsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            try {
                permit.tenants().create(TenantCreate.builder("acme", "Acme Inc").build());
                System.out.println("Created the tenant acme");
            } catch (ConflictException e) {
                System.out.println("There is already a tenant acme");
            }

            permit.tenants()
                    .addUser(
                            "acme", UserCreate.builder("carol").email("carol@example.com").build());
            for (UserRead user : permit.tenants().allTenantUsers("acme")) {
                System.out.println(user.key() + " belongs to acme");
            }

            // Output:
            // Created the tenant acme
            // carol belongs to acme
        }
    }
}
