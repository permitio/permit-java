package example;

import io.permit.client.Permit;
import io.permit.client.model.ResourceActionCreate;
import io.permit.client.model.ResourceActionRead;

import java.util.List;
import java.util.TreeSet;

/**
 * Adds an action to a resource, and allows it to a role. The environment has the resource {@code
 * document} and the role {@code editor}.
 */
public final class ResourceActionsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            ResourceActionRead share =
                    permit.resourceActions()
                            .create(
                                    "document",
                                    ResourceActionCreate.builder("share", "Share").build());
            System.out.println("Created the action " + share.key());

            // Nobody may do a new action until a role or a condition set rule allows it.
            var editor = permit.roles().assignPermissions("editor", List.of("document:share"));
            // The API returns the permissions in any order.
            System.out.println(editor.key() + " has " + new TreeSet<>(editor.permissions()));

            // Output:
            // Created the action share
            // editor has [document:read, document:share, document:write]
        }
    }
}
