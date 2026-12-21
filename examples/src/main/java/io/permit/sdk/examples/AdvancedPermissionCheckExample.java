package io.permit.sdk.examples;

import io.permit.sdk.Permit;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;

import java.io.IOException;
import java.util.HashMap;

/** Supplies user and resource attributes, an instance key and an explicit tenant. */
public final class AdvancedPermissionCheckExample {
    private final Permit permit;

    public AdvancedPermissionCheckExample(Permit permit) {
        this.permit = permit;
    }

    public boolean checkPermissionWithAttributes(String userKey, String resourceKey, String tenant)
            throws IOException, PermitApiError {
        HashMap<String, Object> userAttributes = new HashMap<>();
        userAttributes.put("department", "engineering");
        User user = new User.Builder(userKey).withAttributes(userAttributes).build();

        HashMap<String, Object> resourceAttributes = new HashMap<>();
        resourceAttributes.put("classification", "internal");
        Resource resource =
                new Resource.Builder("document")
                        .withKey(resourceKey)
                        .withTenant(tenant)
                        .withAttributes(resourceAttributes)
                        .build();
        return permit.check(user, "edit", resource);
    }

    public static void main(String[] args) throws IOException, PermitApiError {
        AdvancedPermissionCheckExample example =
                new AdvancedPermissionCheckExample(BasicPermissionCheckExample.client());
        boolean allowed = example.checkPermissionWithAttributes("alice", "plan", "office");
        System.out.println(allowed ? "Allowed" : "Denied");
    }
}
