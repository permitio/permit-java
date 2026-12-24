package example;

import io.permit.client.Permit;
import io.permit.client.model.PolicyGuardRuleCreate;
import io.permit.client.model.PolicyGuardRuleRead;
import io.permit.client.model.PolicyGuardScopeCreate;
import io.permit.client.model.PolicyGuardScopeDetailCreate;

import java.time.Duration;
import java.util.List;

/**
 * Guards a project, and locks a permission in all of its environments. The API key is one of the
 * organization, which has no guard scope yet. The environments have the role {@code viewer} and the
 * resource {@code document}. Policy guards are early access.
 */
public final class PolicyGuardsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            String projectId = permit.projects().get("shop").id();
            permit.policyGuards()
                    .createScope(
                            PolicyGuardScopeCreate.builder("company")
                                    .policyGuardScopeDetails(
                                            List.of(
                                                    PolicyGuardScopeDetailCreate.builder(projectId)
                                                            .build()))
                                    .build());

            // The API creates the rule in a task. Check the environments before you rely on it.
            var viewersRead =
                    PolicyGuardRuleCreate.builder("document", "read", true)
                            .roleKey("viewer")
                            .build();
            permit.policyGuards().createRule("company", viewersRead, Duration.ZERO);

            for (PolicyGuardRuleRead rule : permit.policyGuards().allRules("company")) {
                System.out.println(rule.roleKey() + " may " + rule.actionKey() + " a document");
            }

            // Output:
            // viewer may read a document
        }
    }
}
