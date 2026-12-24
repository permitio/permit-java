package example;

import io.permit.client.NotFoundException;
import io.permit.client.Permit;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceRead;

import java.util.Map;

/**
 * Saves one document of a tenant with an attribute, and reads another that may not exist. The
 * environment has the resource {@code document} and the tenant {@code engineering}.
 */
public final class ResourceInstancesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceInstanceRead report =
                    permit.resourceInstances()
                            .create(
                                    ResourceInstanceCreate.builder(
                                                    "report-8", "document", "engineering")
                                            .attributes(Map.of("confidential", true))
                                            .build());
            System.out.println(report.key() + " has " + report.attributes());

            try {
                permit.resourceInstances().get("document:report-9");
            } catch (NotFoundException e) {
                System.out.println("There is no report-9");
            }

            // Output:
            // report-8 has {confidential=true}
            // There is no report-9
        }
    }
}
