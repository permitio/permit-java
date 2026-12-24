package example;

import io.permit.client.ConflictException;
import io.permit.client.Permit;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.ProjectRead;

/** Creates a project, or uses the one that exists. The API key is one of the organization. */
public final class ProjectsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ProjectRead billing;
            try {
                billing =
                        permit.projects()
                                .create(ProjectCreate.builder("billing", "Billing").build());
            } catch (ConflictException e) {
                billing = permit.projects().get("billing");
            }
            System.out.println("The project " + billing.key() + " is ready");

            // Output:
            // The project billing is ready
        }
    }
}
