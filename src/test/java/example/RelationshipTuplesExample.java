package example;

import io.permit.client.Permit;
import io.permit.client.RelationshipTupleListOptions;
import io.permit.client.model.RelationshipTupleCreate;
import io.permit.client.model.RelationshipTupleRead;

/**
 * Puts a document into a folder, and lists what the folder holds. The resource {@code document} has
 * the relation {@code parent} to the resource {@code folder}.
 */
public final class RelationshipTuplesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            permit.relationshipTuples()
                    .create(
                            RelationshipTupleCreate.builder(
                                            "folder:reports", "parent", "document:report-7")
                                    .build());

            var inFolder = RelationshipTupleListOptions.builder().subject("folder:reports").build();
            for (RelationshipTupleRead tuple : permit.relationshipTuples().all(inFolder)) {
                System.out.println(tuple.objectKey() + " is in " + tuple.subject());
            }

            // Output:
            // document:report-7 is in folder:reports
        }
    }
}
