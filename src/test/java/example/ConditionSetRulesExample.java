package example;

import io.permit.client.ConditionSetRuleListOptions;
import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.ConditionSetRuleCreate;
import io.permit.client.model.ConditionSetRuleRead;

/**
 * Lets the users of one set read the documents of another. The environment has the user set {@code
 * employees} and the resource set {@code public_documents}. {@link ConditionSetsExample} shows how
 * to create such sets.
 */
public final class ConditionSetRulesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var rule =
                    ConditionSetRuleCreate.builder("employees", "document:read", "public_documents")
                            .build();
            try {
                permit.conditionSetRules().create(rule);
            } catch (ConflictException e) {
                System.out.println("There is already such a rule");
            }

            var ofEmployees = ConditionSetRuleListOptions.builder().userSet("employees").build();
            for (ConditionSetRuleRead found : permit.conditionSetRules().all(ofEmployees)) {
                System.out.println(found.permission() + " on " + found.resourceSet());
            }

            // Output:
            // document:read on public_documents
        }
    }
}
