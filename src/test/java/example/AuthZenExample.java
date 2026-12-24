package example;

import io.permit.client.AuthZenDecision;
import io.permit.client.AuthZenEvaluation;
import io.permit.client.AuthZenResource;
import io.permit.client.AuthZenSubject;
import io.permit.client.Permit;

import java.util.List;

/**
 * Asks the PDP in the terms of AuthZEN. The user {@code alice} has the role {@code viewer} in the
 * tenant {@code engineering}, which may read documents.
 */
public final class AuthZenExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            AuthZenSubject alice = AuthZenSubject.of("user", "alice");
            // Always name the tenant: these questions don't use the default tenant of the client.
            AuthZenResource report =
                    AuthZenResource.of("document", "report-7").inTenant("engineering");

            List<AuthZenDecision> decisions =
                    permit.authZen()
                            .evaluations(
                                    List.of(
                                            AuthZenEvaluation.of(alice, "read", report),
                                            AuthZenEvaluation.of(alice, "write", report)));
            System.out.println("Read: " + decisions.get(0).decision());
            System.out.println("Write: " + decisions.get(1).decision());

            // Output:
            // Read: true
            // Write: false
        }
    }
}
