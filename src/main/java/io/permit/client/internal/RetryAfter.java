package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

/** Reads the {@code Retry-After} header. */
public final class RetryAfter {
    private RetryAfter() {}

    /**
     * Returns how long the server asks the client to wait.
     *
     * @param header the header value, in seconds or as an HTTP date, or null
     * @param now the current time
     * @return the wait, which is zero for a date in the past, or null if there is no valid value
     */
    public static @Nullable Duration parse(@Nullable String header, Instant now) {
        if (header == null) return null;
        String value = header.strip();
        try {
            if (!value.isEmpty() && value.chars().allMatch(c -> c >= '0' && c <= '9')) {
                return Duration.ofSeconds(Long.parseLong(value));
            }
            Instant date = Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value));
            return date.isAfter(now) ? Duration.between(now, date) : Duration.ZERO;
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
    }
}
