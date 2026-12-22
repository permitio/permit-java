package io.permit.sdk.api.models;

import java.util.ArrayList;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.api.ResourcesApi} to create and update
 *     resources.
 */
@Deprecated
public class SyncedResources {
    private ArrayList<ResourceSpec> resources;
}
