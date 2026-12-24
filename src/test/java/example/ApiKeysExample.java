package example;

import io.permit.client.Permit;
import io.permit.client.model.Secret;
import io.permit.client.model.UserCreate;

/**
 * Reads the API key of an environment, and works in that environment with it. The API key of the
 * application is one of the project {@code shop} or of the organization.
 */
public final class ApiKeysExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            Secret secret = permit.apiKeys().getEnvironmentKey("shop", "staging").secret();
            if (secret == null) {
                throw new IllegalStateException("The reply has no secret");
            }
            // A secret does not print. Keep what reveal() returns out of logs too.
            System.out.println("The key of staging: " + secret);

            try (Permit staging = Permit.builder().apiKey(secret.reveal()).build()) {
                var saved = staging.users().sync(UserCreate.builder("alice").build());
                System.out.println("Saved " + saved.user().key() + " in staging");
            }

            // Output:
            // The key of staging: [REDACTED]
            // Saved alice in staging
        }
    }
}
