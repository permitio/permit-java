package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** A call that ended without a complete reply. */
public final class NoReplyException extends Exception {
    private static final long serialVersionUID = 1L;

    /** Why the call ended. */
    public enum Reason {
        /** The connection could not be opened, or was lost. The cause says more. */
        CONNECTION,
        /** A proxy on the way to the server asks for a password. */
        PROXY_PASSWORD,
        /** The time limit of the call passed. */
        TIMEOUT,
        /** The calling thread was interrupted. */
        INTERRUPTED,
        /** The client was closed. */
        CLOSED
    }

    private final Reason reason;

    NoReplyException(Reason reason, @Nullable Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    /**
     * Returns why the call ended.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Returns what failed.
     *
     * @return the cause, or this exception if there is none
     */
    public Throwable failure() {
        return Objects.requireNonNullElse(getCause(), this);
    }
}
