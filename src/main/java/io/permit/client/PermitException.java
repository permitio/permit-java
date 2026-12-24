package io.permit.client;

import org.jspecify.annotations.Nullable;

/**
 * A call that failed. The SDK never turns a failure into a decision: a check that throws did not
 * allow or deny anything.
 *
 * <p>Messages and causes hold no API key, request header or raw reply.
 */
public class PermitException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String operation;

    PermitException(String operation, String message, @Nullable Throwable cause) {
        super(operation + ": " + message, cause);
        this.operation = operation;
    }

    /**
     * Returns the name of the operation that failed, such as {@code check} or {@code get_user}.
     * Each operation has its own name, which the log of the client shows too.
     *
     * @return the name
     */
    public final String operation() {
        return operation;
    }
}
