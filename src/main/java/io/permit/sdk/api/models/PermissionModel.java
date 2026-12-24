package io.permit.sdk.api.models;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Permissions are strings in {@link
 *     io.permit.sdk.openapi.models.RoleRead}.
 */
@Deprecated
public class PermissionModel {
    public String id = null;
    public String name = null;
    public String scope = null;
    public String resourceId = null;
    public String actionId = null;
}
