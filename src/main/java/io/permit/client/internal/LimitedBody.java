package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * A reply body up to a limit, so that a reply cannot fill the memory.
 *
 * @param bytes the body, or its start
 * @param cut whether the body goes on after the limit
 */
record LimitedBody(ByteArrayOutputStream bytes, boolean cut) {
    /** The most bytes of a successful reply. */
    static final int MAX = 64 << 20;

    /** The most bytes of an error reply, of which an exception keeps only a part. */
    static final int MAX_ERROR = 1 << 20;

    static HttpResponse.BodySubscriber<LimitedBody> subscriber(HttpResponse.ResponseInfo reply) {
        return new Subscriber(Reply.isSuccess(reply.statusCode()) ? MAX : MAX_ERROR);
    }

    private static final class Subscriber implements HttpResponse.BodySubscriber<LimitedBody> {
        private final int limit;
        private final CompletableFuture<LimitedBody> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.@Nullable Subscription subscription;

        Subscriber(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<LimitedBody> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            value.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (result.isDone()) return;
                byte[] part = new byte[Math.min(buffer.remaining(), limit - bytes.size())];
                buffer.get(part);
                bytes.writeBytes(part);
                if (buffer.hasRemaining()) {
                    // This closes the connection, because the rest of the reply is still on it.
                    if (subscription != null) subscription.cancel();
                    result.complete(new LimitedBody(bytes, true));
                }
            }
        }

        @Override
        public void onError(Throwable failure) {
            result.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            result.complete(new LimitedBody(bytes, false));
        }
    }
}
