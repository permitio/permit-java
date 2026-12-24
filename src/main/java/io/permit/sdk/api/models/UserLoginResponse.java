package io.permit.sdk.api.models;

import java.util.Map;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use {@link ElementsLoginResult}.
 */
@Deprecated
public class UserLoginResponse {
    public String error = null;
    public String token = null;
    public String extra = null;
    public String redirectUrl = null;
    public Map<String, String> content = null;
}
