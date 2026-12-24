package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

/**
 * How often a call is sent again, and how long it waits first.
 *
 * @param max the most retries after the first attempt
 * @param maxBackoff the longest wait when the reply does not ask for one
 * @param jitter returns the wait in nanoseconds, given the longest one
 */
public record Retries(int max, Duration maxBackoff, LongUnaryOperator jitter) {
    /** Three retries that wait at most 5 seconds each. */
    public static final Retries DEFAULT = new Retries(3, Duration.ofSeconds(5));

    private static final Duration FIRST_BACKOFF = Duration.ofMillis(200);
    private static final Duration MAX_RETRY_AFTER = Duration.ofSeconds(60);
    private static final int MAX_DOUBLINGS = 20;

    /**
     * Creates a policy with random waits.
     *
     * @param max the most retries after the first attempt
     * @param maxBackoff the longest wait when the reply does not ask for one
     */
    public Retries(int max, Duration maxBackoff) {
        this(max, maxBackoff, longest -> ThreadLocalRandom.current().nextLong(longest + 1));
    }

    /**
     * Returns how long to wait before the next attempt.
     *
     * @param attempt the number of the attempt that failed, from 1
     * @param retryAfter the wait that the reply asks for, or null
     * @return the wait, or null if the call ends with this attempt
     */
    @Nullable Duration waitAfter(int attempt, @Nullable Duration retryAfter) {
        if (attempt > max) return null;
        if (retryAfter != null) {
            return retryAfter.compareTo(MAX_RETRY_AFTER) > 0 ? null : retryAfter;
        }
        Duration longest = FIRST_BACKOFF.multipliedBy(1L << Math.min(attempt - 1, MAX_DOUBLINGS));
        if (longest.compareTo(maxBackoff) > 0) longest = maxBackoff;
        return Duration.ofNanos(jitter.applyAsLong(longest.toNanos()));
    }
}
