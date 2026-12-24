package io.permit.client;

import org.jspecify.annotations.Nullable;

/**
 * A reply that reports success but does not have the expected content, such as a decision that is
 * missing or is not a boolean.
 */
public final class UnexpectedResponseException extends PermitException {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final @Nullable String requestId;

    UnexpectedResponseException(
            String operation, int status, @Nullable String requestId, String message) {
        super(operation, message, null);
        this.status = status;
        this.requestId = requestId;
    }

    /**
     * Returns the HTTP status.
     *
     * @return the status, such as 200
     */
    public int status() {
        return status;
    }

    /**
     * Returns the ID that Permit support can find the request by.
     *
     * @return the request ID, or null if the reply has none
     */
    public @Nullable String requestId() {
        return requestId;
    }
}
