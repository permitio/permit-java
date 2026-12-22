package io.permit.sdk.api.models;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.RoleAssignmentRead}.
 */
@Deprecated
public class RoleAssignmentModel {
    public String id = null;
    public RoleModel role = null;
    public String user = null;
    public String scope = null;
}
