package example;

import io.permit.client.ForbiddenException;
import io.permit.client.Permit;
import io.permit.client.model.AccessRequestCreateDetails;
import io.permit.client.model.AccessRequestRead;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestUserCreate;

/**
 * Asks for a role as one user, and approves it as another. Both are in the tenant {@code
 * engineering}. The Elements configuration {@code document-access} is an approval flow in which the
 * role of {@code dana} has level 1, and the role {@code editor} has level 3. Access requests are
 * early access.
 */
public final class AccessRequestsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var editor = AccessRequestCreateDetails.builder("engineering", "editor").build();
            AccessRequestRead asked =
                    permit.accessRequests()
                            .create(
                                    "document-access",
                                    "alice",
                                    "engineering",
                                    AccessRequestUserCreate.builder(editor)
                                            .reason("I write the next report")
                                            .build());
            System.out.println("The request of alice is " + asked.status().value());

            try {
                AccessRequestRead reviewed =
                        permit.accessRequests()
                                .approve(
                                        "document-access",
                                        "dana",
                                        "engineering",
                                        asked.id(),
                                        AccessRequestReview.builder()
                                                .reviewerComment("Welcome")
                                                .build());
                System.out.println("Now it is " + reviewed.status().value());
            } catch (ForbiddenException e) {
                System.out.println("dana is no reviewer, or somebody was faster");
            }

            // Output:
            // The request of alice is pending
            // Now it is approved
        }
    }
}
