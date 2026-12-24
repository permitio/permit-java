package example;

import io.permit.client.Permit;
import io.permit.client.model.DerivedRoleRuleCreate;
import io.permit.client.model.DerivedRoleRuleRead;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.ResourceRoleRead;

import java.util.List;

/**
 * Creates a role on single documents, and gives it to the owner of the folder too. The environment
 * has the role {@code owner} of the resource {@code folder}, and the relation {@code parent} from a
 * document to its folder.
 */
public final class ResourceRolesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceRoleRead editor =
                    permit.resourceRoles()
                            .create(
                                    "document",
                                    ResourceRoleCreate.builder("editor", "Editor")
                                            .permissions(List.of("read", "write"))
                                            .build());
            System.out.println("Created the role " + editor.key());

            DerivedRoleRuleRead rule =
                    permit.resourceRoles()
                            .createRoleDerivation(
                                    "document",
                                    "editor",
                                    DerivedRoleRuleCreate.builder("owner", "folder", "parent")
                                            .build());
            System.out.println(
                    "The " + rule.role() + " of a " + rule.onResource() + " gets it on documents");

            // Output:
            // Created the role editor
            // The owner of a folder gets it on documents
        }
    }
}
