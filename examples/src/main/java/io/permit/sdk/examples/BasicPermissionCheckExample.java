package io.permit.sdk.examples;

import io.permit.sdk.Permit;
import io.permit.sdk.PermitConfig;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;

import java.io.IOException;

/** Checks a single permission using a user key and resource type. */
public final class BasicPermissionCheckExample {
    private final Permit permit;

    public BasicPermissionCheckExample(Permit permit) {
        this.permit = permit;
    }

    public boolean checkPermission(String userKey, String action, String resourceType)
            throws IOException, PermitApiError {
        return permit.check(User.fromString(userKey), action, Resource.fromString(resourceType));
    }

    static Permit client() {
        String token = System.getenv("PERMIT_API_KEY");
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException("Set PERMIT_API_KEY for a disposable environment.");
        }
        String pdp = System.getenv().getOrDefault("PDP_URL", "http://localhost:7766");
        return new Permit(new PermitConfig.Builder(token).withPdpAddress(pdp).build());
    }

    public static void main(String[] args) throws IOException, PermitApiError {
        BasicPermissionCheckExample example = new BasicPermissionCheckExample(client());
        boolean allowed = example.checkPermission("alice", "read", "document");
        System.out.println(allowed ? "Allowed" : "Denied");
    }
}
