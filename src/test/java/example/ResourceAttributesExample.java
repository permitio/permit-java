package example;

import io.permit.client.Permit;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.ResourceInstanceUpdate;

import java.util.Map;

/**
 * Defines an attribute of documents, and sets it on one of them. The environment has the document
 * {@code report-7}.
 */
public final class ResourceAttributesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceAttributeRead pages =
                    permit.resourceAttributes()
                            .create(
                                    "document",
                                    ResourceAttributeCreate.builder("pages", AttributeType.NUMBER)
                                            .build());
            System.out.println(pages.key() + " is a " + pages.type().value());

            // These replace all attributes that the document has.
            var report =
                    permit.resourceInstances()
                            .update(
                                    "document:report-7",
                                    ResourceInstanceUpdate.builder()
                                            .attributes(Map.of("pages", 12))
                                            .build());
            System.out.println(report.key() + " has " + report.attributes());

            // Output:
            // pages is a number
            // report-7 has {pages=12}
        }
    }
}
