package io.permit.sdk.api.models;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.ResourceRead}.
 */
@Deprecated
public class ResourceModel {
    public String id = null;
    public String type = null;
    public String name = null;
    public String path = null;
    public String description = null;
    public HashMap<String, Object> attributes = null;
    public Boolean isBuiltIn = null;
    public ArrayList<ActionModel> actions = null;
}
