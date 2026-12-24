package example;

import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;

public final class DocumentAccess {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            boolean allowed = permit.check(User.of("alice"), "read", Resource.of("document"));
            System.out.println(allowed ? "Allowed" : "Denied");
        }
    }
}
