package io.permit.client;

import org.jspecify.annotations.Nullable;

import java.time.Duration;

/** The Permit API or the PDP got too many requests (status 429). */
public final class RateLimitedException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    private final @Nullable Duration retryAfter;

    RateLimitedException(Reply reply, @Nullable Duration retryAfter) {
        super(reply);
        this.retryAfter = retryAfter;
    }

    /**
     * Returns how long the server asks the client to wait before the next request.
     *
     * @return the wait, or null if the reply does not say
     */
    public @Nullable Duration retryAfter() {
        return retryAfter;
    }
}
