package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.UncheckedIOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

/** Sets a system property that the JDK reads once, so it does not change any HTTP client. */
class SingleUseBodyTest {
    private static final String SETTING = "jdk.httpclient.enableAllMethodRetry";

    private final BodyPublisher body = BodyPublishers.ofString("four");
    private String before;

    @BeforeEach
    void keepTheSetting() {
        before = System.getProperty(SETTING);
        System.clearProperty(SETTING);
    }

    @AfterEach
    void restoreTheSetting() {
        if (before == null) {
            System.clearProperty(SETTING);
        } else {
            System.setProperty(SETTING, before);
        }
    }

    @Test
    void leavesTheBodyAsItIsUnlessEveryMethodIsSentAgain() {
        assertSame(body, SingleUseBody.ifNeeded(body));
        System.setProperty(SETTING, "false");
        assertSame(body, SingleUseBody.ifNeeded(body));
    }

    @Test
    void sendsTheBodyThatItWraps() throws Exception {
        System.setProperty(SETTING, "true");
        List<String> parts = new ArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        SingleUseBody.ifNeeded(body)
                .subscribe(
                        new Flow.Subscriber<ByteBuffer>() {
                            @Override
                            public void onSubscribe(Flow.Subscription subscription) {
                                subscription.request(Long.MAX_VALUE);
                            }

                            @Override
                            public void onNext(ByteBuffer item) {
                                parts.add(StandardCharsets.UTF_8.decode(item).toString());
                            }

                            @Override
                            public void onError(Throwable error) {
                                done.completeExceptionally(error);
                            }

                            @Override
                            public void onComplete() {
                                done.complete(null);
                            }
                        });
        done.get(5, TimeUnit.SECONDS);
        assertEquals("four", String.join("", parts));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "true", "TRUE"})
    void givesItsLengthOnceIfEveryMethodIsSentAgain(String value) {
        System.setProperty(SETTING, value);
        BodyPublisher once = SingleUseBody.ifNeeded(body);
        assertEquals(4, once.contentLength());
        assertThrows(UncheckedIOException.class, once::contentLength);
    }
}
