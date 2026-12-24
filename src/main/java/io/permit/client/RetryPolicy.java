package io.permit.client;

import io.permit.client.internal.Retries;

import java.time.Duration;

/**
 * How often the client sends a request again, and how long it waits first.
 *
 * <p>The client sends a request again after status 429, and also after status 500, 502, 503 or 504
 * or a lost connection if sending it twice is safe, such as assigning a role or creating a
 * relationship tuple. After such a failure it does not repeat any other {@code create}, an {@code
 * update}, {@code assignPermissions}, or a call that approves, denies or cancels a request, as the
 * server may have acted on it. {@link ApiKeysService#rotateSecret} is never sent again, also not
 * after status 429.
 *
 * <p>If a request to delete one object by its key is repeated after such a failure and finds no
 * such object, the delete succeeds, because the first request may have deleted it. The client
 * cannot tell this from a wrong key or environment. Other removals, such as {@link
 * RoleAssignmentsService#unassign}, throw {@link NotFoundException} then.
 *
 * <p>Every wait counts toward the timeout of the call. The client waits as long as a {@code
 * Retry-After} header asks, up to a minute.
 */
public final class RetryPolicy {
    /** Three retries, with a wait of up to 5 seconds before each. */
    static final RetryPolicy DEFAULT = of(Retries.DEFAULT.max(), Retries.DEFAULT.maxBackoff());

    private final int maxRetries;
    private final Duration maxBackoff;

    private RetryPolicy(int maxRetries, Duration maxBackoff) {
        this.maxRetries = maxRetries;
        this.maxBackoff = maxBackoff;
    }

    /**
     * Returns a policy that sends each request once.
     *
     * @return the policy
     */
    public static RetryPolicy none() {
        return of(0, Duration.ZERO);
    }

    /**
     * Returns a policy with other limits. The default is 3 retries and 5 seconds.
     *
     * @param maxRetries the most times that the client sends a request again
     * @param maxBackoff the longest wait before a retry when the reply does not ask for one
     * @return the policy
     * @throws IllegalArgumentException if a limit is negative
     */
    public static RetryPolicy of(int maxRetries, Duration maxBackoff) {
        if (maxRetries < 0) throw new IllegalArgumentException("maxRetries is negative");
        if (maxBackoff.isNegative()) throw new IllegalArgumentException("maxBackoff is negative");
        // A longer wait than an hour has no use, and nanoseconds in a long end at 292 years.
        Duration hour = Duration.ofHours(1);
        return new RetryPolicy(maxRetries, maxBackoff.compareTo(hour) > 0 ? hour : maxBackoff);
    }

    /**
     * Returns the most times that the client sends a request again.
     *
     * @return the number of retries
     */
    public int maxRetries() {
        return maxRetries;
    }

    /**
     * Returns the longest wait before a retry when the reply does not ask for one.
     *
     * @return the wait, of at most an hour
     */
    public Duration maxBackoff() {
        return maxBackoff;
    }

    Retries toRetries() {
        return new Retries(maxRetries, maxBackoff);
    }

    @Override
    public String toString() {
        return "RetryPolicy[maxRetries=" + maxRetries + ", maxBackoff=" + maxBackoff + "]";
    }
}
