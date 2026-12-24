package example;

import io.permit.client.Permit;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.UserCreate;

import java.util.Map;

/** Defines an attribute of users, and saves a user with a value for it. */
public final class UserAttributesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceAttributeRead department =
                    permit.userAttributes()
                            .create(
                                    ResourceAttributeCreate.builder(
                                                    "department", AttributeType.STRING)
                                            .description("Where the user works")
                                            .build());
            System.out.println(department.key() + " is a " + department.type().value());

            permit.users()
                    .sync(
                            UserCreate.builder("alice")
                                    .attributes(Map.of("department", "engineering"))
                                    .build());
            System.out.println(permit.users().get("alice").attributes());

            // Output:
            // department is a string
            // {department=engineering}
        }
    }
}
