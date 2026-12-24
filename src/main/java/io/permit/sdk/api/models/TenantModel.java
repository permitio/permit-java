package io.permit.sdk.api.models;

import java.util.HashMap;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.TenantRead}.
 */
@Deprecated
public class TenantModel {
    public String id = null;
    public String externalId = null;
    public String name = null;
    public String description = null;
    public HashMap<String, Object> settings = null;
    public String organizationId = null;
}
