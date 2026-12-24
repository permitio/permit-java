package io.permit.sdk.api.models;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.RoleAssignmentCreate}.
 */
@Deprecated
public class RoleAssignmentInput {
    public String user = null;
    public String role = null;
    public String scope = null;
}
