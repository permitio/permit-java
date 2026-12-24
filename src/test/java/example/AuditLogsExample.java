package example;

import io.permit.client.AuditLogListOptions;
import io.permit.client.Permit;
import io.permit.client.model.AuditLogRead;

import java.util.List;

/** Shows what a user was denied lately, the newest first. */
public final class AuditLogsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var denied = AuditLogListOptions.builder().users(List.of("bob")).decision(false);
            // One page is enough here. all(...) reads the older ones too.
            for (AuditLogRead log : permit.auditLogs().list(denied.build()).items()) {
                System.out.println(
                        log.userKey() + " may not " + log.action() + " a " + log.resourceType());
            }

            // Output:
            // bob may not write a document
        }
    }
}
