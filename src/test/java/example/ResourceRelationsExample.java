package example;

import io.permit.client.Permit;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.RelationRead;

/**
 * Says that a document can be the parent of a comment. The environment has the resources {@code
 * document} and {@code comment}. {@link RelationshipTuplesExample} then connects two objects.
 */
public final class ResourceRelationsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            // The relation belongs to the comment, and names the document as its subject.
            permit.resourceRelations()
                    .create(
                            "comment",
                            RelationCreate.builder("parent", "Parent", "document").build());

            for (RelationRead relation : permit.resourceRelations().all("comment")) {
                System.out.println(
                        "The " + relation.key() + " of a comment: " + relation.subjectResource());
            }

            // Output:
            // The parent of a comment: document
        }
    }
}
