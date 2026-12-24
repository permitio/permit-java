package example;

import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.EnvironmentRead;

/**
 * Creates an environment, and lists all of its project. The API key is one of the project {@code
 * shop} or of the organization.
 */
public final class EnvironmentsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            try {
                permit.environments()
                        .create("shop", EnvironmentCreate.builder("testing", "Testing").build());
            } catch (ConflictException e) {
                System.out.println("There is already an environment testing");
            }

            // The API returns them in any order.
            var keys =
                    permit.environments().all("shop").stream()
                            .map(EnvironmentRead::key)
                            .sorted()
                            .toList();
            System.out.println("shop has " + keys);

            // Output:
            // shop has [staging, testing]
        }
    }
}
