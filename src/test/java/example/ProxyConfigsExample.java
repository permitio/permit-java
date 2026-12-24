package example;

import io.permit.client.Permit;
import io.permit.client.model.AuthMechanism;
import io.permit.client.model.MappingRule;
import io.permit.client.model.MappingRuleHttpMethod;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigRead;
import io.permit.client.model.ProxyConfigSecret;

import java.util.List;

/**
 * Lets the Permit proxy call a service with its token, for users who may read a document. {@code
 * REPORTS_TOKEN} is the token of the service.
 */
public final class ProxyConfigsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            MappingRule rule =
                    MappingRule.builder(
                                    MappingRuleHttpMethod.GET,
                                    "https://reports.example.com/documents",
                                    "document")
                            .action("read")
                            .build();
            ProxyConfigRead reports =
                    permit.proxyConfigs()
                            .create(
                                    ProxyConfigCreate.builder("reports", "Reports")
                                            .authMechanism(AuthMechanism.BEARER)
                                            .secret(
                                                    ProxyConfigSecret.bearer(
                                                            System.getenv("REPORTS_TOKEN")))
                                            .mappingRules(List.of(rule))
                                            .build());
            for (MappingRule mapped : reports.mappingRules()) {
                System.out.println(mapped.httpMethod().value() + " " + mapped.url());
                System.out.println("needs " + mapped.action() + " on " + mapped.resource());
            }

            // Output:
            // get https://reports.example.com/documents
            // needs read on document
        }
    }
}
