package io.permit.sdk.api;

/**
 * The SDK never throws this type.
 *
 * @deprecated Removed in 3.0. Catch {@link PermitApiError}.
 */
@Deprecated
public class PermitApiException extends Throwable {
    private static final long serialVersionUID = -4768691680281537585L;

    public PermitApiException(String s) {
        super(s);
    }
}
