package io.permit.sdk.api.models;

import java.util.ArrayList;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use the array that {@link io.permit.sdk.api.ResourcesApi#list()}
 *     returns.
 */
@Deprecated
public class ResourceList {
    public String url = null;
    public ArrayList<ResourceModel> data = null;
}
