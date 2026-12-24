package io.permit.sdk.api.models;

import java.util.HashMap;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.ResourceActionRead}.
 */
@Deprecated
public class ActionModel {
    public String id = null;
    public String name = null;
    public String title = null;
    public String description = null;
    public String path = null;
    public HashMap<String, Object> attributes = null;
    public String permissionName = null;
    public Boolean isBuiltIn = null;
}
