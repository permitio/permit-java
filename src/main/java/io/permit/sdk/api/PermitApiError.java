package io.permit.sdk.api;

import com.google.gson.Gson;
import com.google.gson.internal.LinkedTreeMap;

public class PermitApiError extends Exception {
    private static final long serialVersionUID = -3777622252205130519L;

    private final int responseCode;
    private final String rawResponse;

    public PermitApiError(String s, int responseCode, String responseString) {
        super(s);
        this.responseCode = responseCode;
        this.rawResponse = responseString;
    }

    public int getResponseCode() {
        return responseCode;
    }

    public String getRawResponse() {
        return rawResponse;
    }

    // Existing 2.x callers may assign the result to differently parameterized maps.
    /**
     * Returns the body of the error response as a map.
     *
     * @deprecated Removed in 3.0. Parse {@link #getRawResponse()} with the JSON library of your
     *     application.
     */
    @Deprecated
    @SuppressWarnings("rawtypes")
    public LinkedTreeMap getErrorObject() {
        return new Gson().fromJson(rawResponse, LinkedTreeMap.class);
    }
}
