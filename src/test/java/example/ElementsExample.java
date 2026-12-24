package example;

import io.permit.client.Permit;

/**
 * Logs a user in to Permit Elements. The user is {@code alice} of the tenant {@code engineering}.
 * Take both from the session that your application authenticated.
 */
public final class ElementsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            var login = permit.elements().loginAs("alice", "engineering");
            // A login that Permit refuses does not throw.
            if (login.error() != null) {
                throw new IllegalStateException("The login failed: " + login.error());
            }

            // The URL logs the user in, so send it only to the browser of this user.
            String url = login.redirectUrl().reveal();
            System.out.println("Redirect alice: " + url.startsWith("https://"));

            // Output:
            // Redirect alice: true
        }
    }
}
