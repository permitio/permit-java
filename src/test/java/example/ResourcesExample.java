package example;

import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceRead;

import java.util.Map;

/** Creates a type of object to protect, with the actions that users can do on it. */
public final class ResourcesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            Map<String, ActionBlockEditable> actions =
                    Map.of(
                            "read", ActionBlockEditable.builder().build(),
                            "pay", ActionBlockEditable.builder().build());
            try {
                permit.resources()
                        .create(ResourceCreate.builder("invoice", "Invoice", actions).build());
                System.out.println("Created the resource invoice");
            } catch (ConflictException e) {
                System.out.println("There is already a resource invoice");
            }

            ResourceRead invoice = permit.resources().get("invoice");
            System.out.println("Can it be paid? " + invoice.actions().containsKey("pay"));

            // Output:
            // Created the resource invoice
            // Can it be paid? true
        }
    }
}
