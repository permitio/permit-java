package io.permit.sdk.api.models;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.openapi.models.TenantCreate}.
 */
@Deprecated
public class TenantInput {
    public String key = null;
    public String name = null;
    public String description = null;
}
