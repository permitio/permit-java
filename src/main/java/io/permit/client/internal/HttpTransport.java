package io.permit.client.internal;

import io.permit.client.internal.NoReplyException.Reason;

import org.jspecify.annotations.Nullable;

import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

/**
 * Sends calls to the Permit API and the PDP over shared connections.
 *
 * <p>One time limit covers the whole call: connecting, every attempt, the waits between them and
 * reading the reply. {@link HttpRequest.Builder#timeout} is not used, because it stops counting
 * when the headers arrive.
 *
 * <p>The JDK also resends some requests below this class: a GET once per attempt when the
 * connection closes without a reply, and any request whose connection could not be opened. The JDK
 * setting {@code jdk.httpclient.enableAllMethodRetry} extends the first rule to every method, which
 * {@link SingleUseBody} prevents for a request that is not safe to repeat.
 */
public final class HttpTransport implements AutoCloseable {
    /**
     * The first version whose client sends our Authorization header when it has an authenticator.
     */
    private static final int KEEPS_AUTHORIZATION = 24;

    private final Clients clients;
    private final Retries retries;
    private final System.Logger logger;

    /** The transport that this one shares connections with, or null if this is that transport. */
    private final @Nullable HttpTransport root;

    private final Set<Activity> activities = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    private HttpTransport(
            Clients clients, Retries retries, System.Logger logger, @Nullable HttpTransport root) {
        this.clients = clients;
        this.retries = retries;
        this.logger = logger;
        this.root = root;
    }

    /** The HTTP clients for the two servers, and those of them that the SDK created. */
    private record Clients(HttpClient api, HttpClient pdp, List<OwnedHttpClient> owned) {
        HttpClient of(Endpoint endpoint) {
            return endpoint.isPdp() ? pdp : api;
        }
    }

    /**
     * Creates a transport with its own HTTP clients. The PDP has a separate one, because name
     * lookups and certificate checks block the few threads of a client.
     *
     * @param retries how often to send a call again
     * @param logger gets one debug line for each attempt
     * @param tls the TLS settings, or null for those of the JVM
     * @return the transport
     */
    public static HttpTransport create(
            Retries retries, System.Logger logger, @Nullable SSLContext tls) {
        OwnedHttpClient api = new OwnedHttpClient(tls);
        OwnedHttpClient pdp = new OwnedHttpClient(tls);
        Clients clients = new Clients(api.get(), pdp.get(), List.of(api, pdp));
        return new HttpTransport(clients, retries, logger, null);
    }

    /**
     * Creates a transport with an HTTP client of the application, which it never closes.
     *
     * @param retries how often to send a call again
     * @param logger gets one debug line for each attempt
     * @param client the application's client
     * @return the transport
     * @throws IllegalArgumentException if the client follows redirects, because it would send the
     *     API key to another host, or if it has an authenticator before Java 24, where it would not
     *     send the API key at all
     */
    public static HttpTransport using(Retries retries, System.Logger logger, HttpClient client) {
        if (client.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException(
                    "The HTTP client must not follow redirects, which could send the API key to"
                            + " another host");
        }
        if (client.authenticator().isPresent()
                && Runtime.version().feature() < KEEPS_AUTHORIZATION) {
            throw new IllegalArgumentException(
                    "An HTTP client with an authenticator does not send the API key before Java"
                            + " 24. Use a later Java, such as 25, or a proxy that needs no"
                            + " password");
        }
        Clients clients = new Clients(client, client, List.of());
        return new HttpTransport(clients, retries, logger, null);
    }

    /**
     * Returns a transport with the same connections. Closing it ends only its own calls. Closing
     * the transport that opened the connections ends the calls of both.
     *
     * @return the new transport
     * @throws IllegalStateException if this transport is closed
     */
    public HttpTransport share() {
        requireOpen();
        return new HttpTransport(clients, retries, logger, root == null ? this : root);
    }

    /**
     * Sends a call and waits for the reply, which can have any status.
     *
     * @param endpoint the server
     * @param call the call
     * @param limit the time for the whole call, with the wait for the server
     * @return the reply to the last attempt
     * @throws NoReplyException if the last attempt got no complete reply, or the transport is
     *     closed
     * @throws IllegalArgumentException if a key or header is not safe to send
     */
    public Reply send(Endpoint endpoint, Call call, Duration limit) throws NoReplyException {
        return send(endpoint, call, limit, wait -> {});
    }

    /**
     * Sends a call like {@link #send(Endpoint, Call, Duration)}, and tells if it ends only because
     * the limit is too short for another attempt.
     *
     * @param endpoint the server
     * @param call the call
     * @param limit the time for the whole call, with the wait for the server
     * @param outOfTime gets the wait before the next attempt, if that does not fit into the limit
     * @return the reply to the last attempt
     * @throws NoReplyException if the last attempt got no complete reply, or the transport is
     *     closed
     * @throws IllegalArgumentException if a key or header is not safe to send
     */
    public Reply send(Endpoint endpoint, Call call, Duration limit, Consumer<Duration> outOfTime)
            throws NoReplyException {
        return tracked(activity -> send(endpoint, call, limit, outOfTime, activity));
    }

    /**
     * Waits for a result that another call gets. Closing this transport ends the wait, and leaves
     * the other call alone.
     *
     * @param <T> the type of the result
     * @param result the result
     * @param limit the longest wait
     * @return the result
     * @throws NoReplyException if the wait ends without a result, or the transport is closed
     */
    public <T> T await(CompletableFuture<T> result, Duration limit) throws NoReplyException {
        long deadline = System.nanoTime() + limit.toNanos();
        // Closing cancels the copy.
        return tracked(activity -> await(result.copy(), deadline, activity));
    }

    private interface Task<T> {
        T run(Activity activity) throws NoReplyException;
    }

    private <T> T tracked(Task<T> task) throws NoReplyException {
        Activity activity = new Activity();
        activities.add(activity);
        if (root != null) root.activities.add(activity);
        try {
            // close() can miss an activity that is added while it runs, so this comes after.
            if (isClosed()) throw new NoReplyException(Reason.CLOSED, null);
            return task.run(activity);
        } finally {
            activities.remove(activity);
            if (root != null) root.activities.remove(activity);
        }
    }

    private Reply send(
            Endpoint endpoint,
            Call call,
            Duration limit,
            Consumer<Duration> outOfTime,
            Activity activity)
            throws NoReplyException {
        long deadline = System.nanoTime() + limit.toNanos();
        Resend resend = call.route().resend();
        boolean unclear = false;
        for (int attempt = 1; ; attempt++) {
            Reply reply = null;
            NoReplyException failure = null;
            Duration retryAfter = null;
            boolean canResend;
            boolean unclearNow;
            try {
                HttpRequest request = request(endpoint, call);
                reply =
                        attempt(
                                () -> exchange(clients.of(endpoint), request, deadline, activity),
                                call.route(),
                                attempt);
                canResend = resend.afterStatus(reply.status(), unclear);
                unclearNow = reply.status() >= 500;
                retryAfter = RetryAfter.parse(reply.retryAfter(), Instant.now());
            } catch (NoReplyException e) {
                failure = e;
                canResend = e.reason() == Reason.CONNECTION && resend.withoutReply();
                unclearNow = mayHaveArrived(e);
            }
            Duration wait = canResend ? retries.waitAfter(attempt, retryAfter) : null;
            if (wait == null || wait.toNanos() >= deadline - System.nanoTime()) {
                if (wait != null) outOfTime.accept(wait);
                if (failure != null) throw failure;
                Reply last = Objects.requireNonNull(reply);
                return unclear ? last.afterUnclearFailure() : last;
            }
            unclear |= unclearNow;
            activity.pause(wait);
        }
    }

    /** Returns whether the server may have got the request that ended like this. */
    static boolean mayHaveArrived(NoReplyException failure) {
        Throwable cause = failure.failure();
        return !(cause instanceof ConnectException
                || cause instanceof HttpConnectTimeoutException
                || cause instanceof SSLHandshakeException
                || cause instanceof RejectedExecutionException);
    }

    private interface Exchange {
        Reply run() throws NoReplyException;
    }

    /** Runs one attempt, and logs how it ended. */
    private Reply attempt(Exchange exchange, Route route, int attempt) throws NoReplyException {
        long start = System.nanoTime();
        String outcome = "failed";
        try {
            Reply reply = exchange.run();
            outcome = "status " + reply.status();
            return reply;
        } catch (NoReplyException e) {
            outcome = e.reason() + " " + e.failure().getClass().getSimpleName();
            throw e;
        } finally {
            if (logger.isLoggable(System.Logger.Level.DEBUG)) {
                logger.log(
                        System.Logger.Level.DEBUG,
                        route.operation()
                                + " "
                                + route.method()
                                + " "
                                + route.template()
                                + ": "
                                + outcome
                                + ", attempt "
                                + attempt
                                + ", "
                                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                                + " ms");
            }
        }
    }

    private Reply exchange(HttpClient client, HttpRequest request, long deadline, Activity activity)
            throws NoReplyException {
        if (Thread.interrupted()) throw interrupted();
        CompletableFuture<HttpResponse<LimitedBody>> exchange;
        try {
            exchange = client.sendAsync(request, LimitedBody::subscriber);
        } catch (RejectedExecutionException e) {
            // close() ended the threads, or the executor of the application takes no more tasks.
            if (isClosed()) throw new NoReplyException(Reason.CLOSED, null);
            throw new NoReplyException(Reason.CONNECTION, e);
        }
        try {
            HttpResponse<LimitedBody> response = await(exchange, deadline, activity);
            // Only a proxy sends this status. For https the JDK gives it without a body.
            if (response.statusCode() == HttpURLConnection.HTTP_PROXY_AUTH) {
                throw new NoReplyException(Reason.PROXY_PASSWORD, null);
            }
            return new Reply(
                    response.statusCode(),
                    response.body(),
                    response.headers().firstValue("X-Request-ID").orElse(null),
                    response.headers().firstValue("Retry-After").orElse(null));
        } finally {
            // This closes the connection of an exchange that did not finish.
            exchange.cancel(true);
        }
    }

    private <T> T await(Future<T> result, long deadline, Activity activity)
            throws NoReplyException {
        activity.start(result);
        try {
            return result.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new NoReplyException(Reason.TIMEOUT, null);
        } catch (InterruptedException e) {
            throw interrupted();
        } catch (CancellationException e) {
            throw new NoReplyException(Reason.CLOSED, null);
        } catch (ExecutionException e) {
            Throwable cause = Objects.requireNonNullElse(e.getCause(), e);
            if (cause instanceof Error error) throw error;
            if (isClosed()) throw new NoReplyException(Reason.CLOSED, null);
            throw new NoReplyException(Reason.CONNECTION, cause);
        }
    }

    /** One call in progress, which close() can end from another thread. */
    private static final class Activity {
        private final CountDownLatch stopped = new CountDownLatch(1);
        private volatile @Nullable Future<?> result;

        void start(Future<?> value) {
            result = value;
            if (stopped.getCount() == 0) value.cancel(true);
        }

        void stop() {
            stopped.countDown();
            Future<?> current = result;
            if (current != null) current.cancel(true);
        }

        void pause(Duration wait) throws NoReplyException {
            try {
                if (stopped.await(wait.toNanos(), TimeUnit.NANOSECONDS)) {
                    throw new NoReplyException(Reason.CLOSED, null);
                }
            } catch (InterruptedException e) {
                throw interrupted();
            }
        }
    }

    /** Sets the interrupt flag again, so that the caller's own code can see it. */
    private static NoReplyException interrupted() {
        Thread.currentThread().interrupt();
        return new NoReplyException(Reason.INTERRUPTED, null);
    }

    private static HttpRequest request(Endpoint endpoint, Call call) {
        Route route = call.route();
        HttpRequest.Builder request =
                endpoint.request(route, call.query(), call.keys().toArray(new String[0]));
        call.headers().forEach(request::setHeader);
        SdkHeaders.ALL.forEach(request::setHeader);
        request.setHeader("Accept", "application/json");
        BodyPublisher body = BodyPublishers.noBody();
        if (call.body() != null) {
            request.setHeader("Content-Type", "application/json");
            body = BodyPublishers.ofString(call.body());
        }
        if (!route.resend().withoutReply()) body = SingleUseBody.ifNeeded(body);
        // With HTTP/2 the JDK fails calls above the stream limit of a connection, and keeps using a
        // connection that no longer answers.
        request.version(HttpClient.Version.HTTP_1_1);
        return request.method(route.method(), body).build();
    }

    private boolean isClosed() {
        return closed || (root != null && root.closed);
    }

    /**
     * Fails if this transport, or the one that opened its connections, is closed.
     *
     * @throws IllegalStateException if it is closed
     */
    public void requireOpen() {
        if (isClosed()) throw new IllegalStateException("The Permit client is closed");
    }

    /**
     * Ends the calls in progress. If this transport created its HTTP client, this also closes the
     * connections and threads. Later calls fail. Closing again does nothing.
     */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        activities.forEach(Activity::stop);
        // The transport that opened the connections closes them.
        if (root == null) clients.owned().forEach(OwnedHttpClient::close);
    }
}
