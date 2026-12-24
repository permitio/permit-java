package example;

import io.permit.client.Permit;
import io.permit.client.model.UserInviteApprove;
import io.permit.client.model.UserInviteCreate;
import io.permit.client.model.UserInviteRead;
import io.permit.client.model.UserInviteStatus;
import io.permit.client.model.UserRead;

/**
 * Invites a person to a tenant, and makes them a user when they accept. The environment has the
 * tenant {@code engineering} and the role {@code viewer}.
 */
public final class UserInvitesExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            // An invite takes the IDs of the role and the tenant, and not their keys.
            String roleId = permit.roles().get("viewer").id();
            String tenantId = permit.tenants().get("engineering").id();
            UserInviteRead invite =
                    permit.userInvites()
                            .create(
                                    UserInviteCreate.builder(
                                                    "carol@example.com",
                                                    roleId,
                                                    tenantId,
                                                    UserInviteStatus.PENDING)
                                            .key("carol")
                                            .build());
            System.out.println("Invited " + invite.email());

            UserRead user =
                    permit.userInvites()
                            .approve(
                                    invite.id(),
                                    UserInviteApprove.builder(invite.email(), "carol").build());
            System.out.println(user.key() + " is a user now");

            // Output:
            // Invited carol@example.com
            // carol is a user now
        }
    }
}
