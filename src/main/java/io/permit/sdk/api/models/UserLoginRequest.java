package io.permit.sdk.api.models;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link io.permit.sdk.api.ElementsApi#loginAs}, which takes the
 *     user and tenant keys.
 */
@Deprecated
public class UserLoginRequest {
    public String userId = null;
    public String tenantId = null;
}
