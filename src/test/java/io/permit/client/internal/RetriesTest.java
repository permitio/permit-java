package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

class RetriesTest {
    @Test
    void waitsARandomTimeUpToTheLongestOne() {
        long longest = 1_000_000_000L;
        long[] waits =
                LongStream.range(0, 50)
                        .map(i -> Retries.DEFAULT.jitter().applyAsLong(longest))
                        .toArray();
        assertTrue(LongStream.of(waits).allMatch(wait -> wait >= 0 && wait <= longest));
        assertTrue(LongStream.of(waits).distinct().count() > 1);
    }
}
