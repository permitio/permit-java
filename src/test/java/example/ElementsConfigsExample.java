package example;

import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsConfigRead;
import io.permit.client.model.ElementsType;

import java.util.List;
import java.util.Map;

/**
 * Creates the configuration of an Element that manages users, for admins. The environment has the
 * role {@code admin}. The configurations of Elements are early access.
 */
public final class ElementsConfigsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            Map<String, Object> settings = Map.of();
            Map<String, List<String>> rolesToLevels = Map.of("LEVEL_1", List.of("admin"));
            try {
                permit.elementsConfigs()
                        .create(
                                ElementsConfigCreate.builder(
                                                "members",
                                                "Members",
                                                ElementsType.USER_MANAGEMENT,
                                                settings,
                                                rolesToLevels)
                                        .build());
            } catch (ConflictException e) {
                System.out.println("There is already a configuration members");
            }

            ElementsConfigRead members = permit.elementsConfigs().get("members");
            System.out.println(members.name() + " is a " + members.elementsType().value());

            // Output:
            // Members is a user_management
        }
    }
}
