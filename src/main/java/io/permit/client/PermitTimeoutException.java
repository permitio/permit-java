package io.permit.client;

/** The call did not finish within its timeout. */
public final class PermitTimeoutException extends PermitConnectionException {
    private static final long serialVersionUID = 1L;

    PermitTimeoutException(String operation, String message) {
        super(operation, message, null);
    }
}
