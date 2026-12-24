package io.permit.client;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How long the PDP container holds its answer to a write until the change reaches it.
 *
 * @param timeout the longest wait. Zero asks for none.
 * @param policy what happens after it, or null to leave that to the container
 */
record SyncWait(Duration timeout, @Nullable SyncPolicy policy) {
    SyncWait {
        if (timeout.isNegative()) throw new IllegalArgumentException("waitForSync is negative");
    }

    /** Returns this wait, with the policy of another one if it has none. */
    SyncWait withDefaults(@Nullable SyncWait other) {
        return policy != null || other == null ? this : new SyncWait(timeout, other.policy);
    }

    Map<String, String> headers() {
        BigDecimal seconds =
                BigDecimal.valueOf(timeout.getSeconds())
                        .add(BigDecimal.valueOf(timeout.getNano(), 9));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Wait-Timeout", seconds.stripTrailingZeros().toPlainString());
        if (policy != null) headers.put("X-Timeout-Policy", policy.header());
        return headers;
    }
}
