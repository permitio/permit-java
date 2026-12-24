package io.permit.sdk.enforcement;

/**
 * A role of a user in a tenant. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.RoleAssignmentRead}.
 */
@Deprecated
public class AssignedRole {
    private String role;
    private String tenant;

    public AssignedRole(String role, String tenant) {
        this.role = role;
        this.tenant = tenant;
    }

    public String getTenant() {
        return tenant;
    }

    public String getRole() {
        return role;
    }
}
