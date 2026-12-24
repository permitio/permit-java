package example;

import io.permit.client.Permit;
import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetType;

import java.util.List;
import java.util.Map;

/**
 * Creates a set of users and a set of documents, for a rule as in {@link ConditionSetRulesExample}.
 * The environment has the resource {@code document} with an attribute {@code confidential}.
 */
public final class ConditionSetsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var staff =
                    permit.conditionSets()
                            .create(
                                    ConditionSetCreate.builder("staff", "Staff")
                                            .type(ConditionSetType.USERSET)
                                            .conditions(
                                                    where(
                                                            "user.email",
                                                            Map.of("contains", "@example.com")))
                                            .build());
            System.out.println(staff.key() + " is a " + staff.type().value());

            // A resource set takes the ID of the resource, and not its key.
            String documentId = permit.resources().get("document").id();
            var open =
                    permit.conditionSets()
                            .create(
                                    ConditionSetCreate.builder("open_documents", "Open documents")
                                            .type(ConditionSetType.RESOURCESET)
                                            .resourceId(documentId)
                                            .conditions(
                                                    where(
                                                            "resource.confidential",
                                                            Map.of("equals", false)))
                                            .build());
            System.out.println(open.key() + " is a " + open.type().value());

            // Output:
            // staff is a userset
            // open_documents is a resourceset
        }
    }

    private static Map<String, Object> where(String attribute, Map<String, Object> test) {
        return Map.of("allOf", List.of(Map.of("allOf", List.of(Map.of(attribute, test)))));
    }
}
