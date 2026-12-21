package io.permit.sdk.examples;

import io.permit.sdk.Permit;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.api.PermitContextError;
import io.permit.sdk.api.models.CreateOrUpdateResult;
import io.permit.sdk.enforcement.User;
import io.permit.sdk.openapi.models.UserRead;

import java.io.IOException;
import java.util.HashMap;

/** Creates or updates a sample user in a disposable environment. */
public final class UserSyncExample {
    private final Permit permit;

    public UserSyncExample(Permit permit) {
        this.permit = permit;
    }

    public CreateOrUpdateResult<UserRead> syncUserWithProfile(String key, String email)
            throws IOException, PermitApiError, PermitContextError {
        HashMap<String, Object> attributes = new HashMap<>();
        attributes.put("department", "engineering");
        User user =
                new User.Builder(key)
                        .withEmail(email)
                        .withFirstName("Alice")
                        .withLastName("Example")
                        .withAttributes(attributes)
                        .build();
        return permit.api.users.sync(user);
    }

    public static void main(String[] args) throws IOException, PermitApiError, PermitContextError {
        UserSyncExample example = new UserSyncExample(BasicPermissionCheckExample.client());
        CreateOrUpdateResult<UserRead> result =
                example.syncUserWithProfile("alice", "alice@example.com");
        System.out.println(result.wasCreated() ? "Created" : "Updated");
    }
}
