package io.permit.sdk.api.models;

import java.util.HashMap;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.ActionBlockEditable}.
 */
@Deprecated
public class ActionSpec {
    public String title = null;
    public String description = null;
    public String path = null;
    public HashMap<String, Object> attributes = null;
}

// export interface ResourceType {

// }
//
// export interface ResourceTypes {
//    resources: ResourceType[];
// }
