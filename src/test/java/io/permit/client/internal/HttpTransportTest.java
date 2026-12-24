package io.permit.client.internal;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpsServer;

import io.permit.client.internal.NoReplyException.Reason;
import io.permit.client.internal.StubServer.Request;
import io.permit.client.internal.json.JsonFormatException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

@Timeout(60)
class HttpTransportTest {
    private static final System.Logger LOGGER = System.getLogger("io.permit.client");
    private static final String KEY = "canary-canary-canary";
    private static final Duration LONG = Duration.ofSeconds(20);
    private static final Duration SHORT = Duration.ofMillis(400);
    private static final Retries NO_WAIT = new Retries(3, Duration.ZERO);

    private StubServer server;
    private Endpoint endpoint;
    private HttpTransport transport;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "{\"allow\":true}"));
        endpoint = Endpoint.pdp("pdpUrl", server.url(), Secret.of("apiKey", KEY));
        transport = HttpTransport.create(NO_WAIT, LOGGER, null);
    }

    @AfterEach
    void stop() throws IOException {
        Thread.interrupted();
        transport.close();
        server.close();
    }

    private static Route route(String method) {
        return new Route("operation", method, "/items/{id}");
    }

    private static Call call(String method) {
        Call call = Call.of(route(method), "one");
        return method.equals("GET") ? call : call.withBody("{\"key\":\"one\"}");
    }

    private Reply send(Call call) throws NoReplyException {
        return transport.send(endpoint, call, LONG);
    }

    private NoReplyException failure(Call call, Duration timeout) {
        return assertThrows(NoReplyException.class, () -> transport.send(endpoint, call, timeout));
    }

    private static long millis(Callable<?> action) throws Exception {
        long start = System.nanoTime();
        action.call();
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static void eventually(Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 200 && !condition.call(); i++) Thread.sleep(25);
        assertTrue(condition.call(), "the condition did not become true in 5 seconds");
    }

    // The request

    @Test
    void sendsMethodUrlHeadersAndBody() throws Exception {
        Call call =
                Call.of(route("PATCH"), "a b")
                        .withQuery(new Query().add("page", "2"))
                        .withHeaders(Map.of("X-Wait-Timeout", "3"))
                        .withBody("{\"name\":\"\u00e9\"}");
        Reply reply = send(call);
        assertEquals(200, reply.status());
        Request request = server.requests().get(0);
        assertEquals("PATCH /items/a%20b?page=2 HTTP/1.1", request.line());
        assertEquals("{\"name\":\"\u00e9\"}", request.body());
        assertEquals("Bearer " + KEY, request.headers().get("Authorization"));
        assertEquals("application/json", request.headers().get("Accept"));
        assertEquals("application/json", request.headers().get("Content-Type"));
        assertEquals("3", request.headers().get("X-Wait-Timeout"));
    }

    @Test
    void namesTheSdkItsVersionAndTheRuntime() throws Exception {
        send(call("GET"));
        Map<String, String> headers = server.requests().get(0).headers();
        String version = System.getProperty("sdk.version");
        assertEquals("java", headers.get("X-Permit-Sdk-Language"));
        assertEquals("java:" + version, headers.get("X-Permit-Sdk-Version"));
        assertEquals(
                "permit-java/" + version + " (Java " + Runtime.version() + ")",
                headers.get("User-Agent"));
        assertFalse(headers.containsKey("Content-Type"));
    }

    @Test
    void doesNotAskPlainHttpToUpgrade() throws Exception {
        send(call("POST"));
        Map<String, String> headers = server.requests().get(0).headers();
        assertFalse(headers.containsKey("Upgrade"));
        assertFalse(headers.containsKey("HTTP2-Settings"));
    }

    @Test
    void doesNotFollowRedirects() throws Exception {
        try (StubServer other = new StubServer(reply(200, "{}"))) {
            server.then(reply(307, "", "Location: " + other.url() + "/items/one"));
            assertEquals(307, send(call("GET")).status());
            assertTrue(other.requests().isEmpty());
        }
    }

    @Test
    void refusesClientThatFollowsRedirects() {
        HttpClient client =
                HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
        assertThrows(
                IllegalArgumentException.class, () -> HttpTransport.using(NO_WAIT, LOGGER, client));
    }

    // The time limit

    @Test
    void silentServerEndsAtDeadline() throws Exception {
        server.then(StubServer.silent());
        long took = millis(() -> failure(call("GET"), SHORT));
        assertTrue(took >= 390 && took < 3000, took + " ms");
        eventually(() -> server.openConnections() == 0);
        assertEquals(1, server.requests().size());
    }

    @Test
    void stalledBodyEndsAtDeadlineAndClosesConnection() throws Exception {
        server.then(StubServer.stall());
        long start = System.nanoTime();
        assertEquals(Reason.TIMEOUT, failure(call("GET"), SHORT).reason());
        long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(took >= 390 && took < 3000, took + " ms");
        eventually(() -> server.openConnections() == 0);
    }

    @Test
    void bodyThatTricklesEndsAtDeadline() {
        server.then((request, out) -> {
            out.write(StubServer.ascii("HTTP/1.1 200 OK\r\nContent-Length: 999\r\n\r\n"));
            for (int i = 0; i < 999; i++) {
                out.write(' ');
                Thread.sleep(20);
            }
            return true;
        });
        assertEquals(Reason.TIMEOUT, failure(call("GET"), SHORT).reason());
    }

    @Test
    void deadlineCoversAllAttempts() throws Exception {
        StubServer.Handler slow = StubServer.delayed(150, reply(503, ""));
        server.then(slow, slow, StubServer.silent());
        long took = millis(() -> failure(call("GET"), Duration.ofMillis(600)));
        assertTrue(took >= 590 && took < 3000, took + " ms");
        assertEquals(3, server.requests().size());
    }

    // Retries

    @ParameterizedTest
    @CsvSource({
        "GET, 429, 4",
        "GET, 500, 4",
        "GET, 502, 4",
        "GET, 503, 4",
        "GET, 504, 4",
        "PUT, 503, 4",
        "DELETE, 503, 4",
        "PUT, 429, 4",
        "POST, 429, 4",
        "POST, 500, 1",
        "POST, 502, 1",
        "POST, 503, 1",
        "POST, 504, 1",
        "PATCH, 429, 4",
        "PATCH, 503, 1",
        "GET, 501, 1",
        "GET, 400, 1",
        "GET, 404, 1",
        "GET, 408, 1",
        "PUT, 409, 1",
        "GET, 200, 1"
    })
    void resendsByMethodAndStatus(String method, int status, int requests) throws Exception {
        StubServer.Handler reply = reply(status, "{}");
        server.then(reply, reply, reply, reply, reply);
        assertEquals(status, send(call(method)).status());
        assertEquals(requests, server.requests().size());
    }

    @ParameterizedTest
    @CsvSource({
        "NEVER, 429, 1", "NEVER, 503, 1", "NEVER, 409, 1",
        "IF_REFUSED, 429, 4", "IF_REFUSED, 503, 1", "IF_REFUSED, 409, 1",
        "IF_FAILED, 429, 4", "IF_FAILED, 503, 4", "IF_FAILED, 409, 1",
        "IF_FAILED_OR_CONFLICT, 409, 4", "IF_FAILED_OR_CONFLICT, 503, 4"
    })
    void operationCanHaveItsOwnRule(Resend resend, int status, int requests) throws Exception {
        StubServer.Handler reply = reply(status, "{}");
        server.then(reply, reply, reply, reply, reply);
        Route route = new Route("operation", "POST", "/items/{id}", resend);
        assertEquals(status, send(Call.of(route, "one").withBody("{}")).status());
        assertEquals(requests, server.requests().size());
    }

    /** The server can still be at work on the first request, and answer the second with 409. */
    @ParameterizedTest
    @CsvSource({"503, 200, 3", "0, 200, 3", "429, 409, 2"})
    void conflictWithItsOwnRequestIsSentAgain(int first, int last, int requests) throws Exception {
        server.then(first == 0 ? StubServer.drop() : reply(first, ""), reply(409, "{}"));
        Route assign = new Route("assign", "POST", "/items/{id}", Resend.IF_FAILED);
        assertEquals(last, send(Call.of(assign, "one").withBody("{}")).status());
        assertEquals(requests, server.requests().size());
    }

    @Test
    void conflictWithAnotherRequestIsReturnedInTheEnd() throws Exception {
        StubServer.Handler conflict = reply(409, "{}");
        server.then(reply(503, ""), conflict, conflict, conflict, conflict);
        assertEquals(409, send(call("PUT")).status());
        assertEquals(4, server.requests().size());
    }

    @Test
    void aRequestWithoutAConnectionDidNotArrive() {
        assertFalse(mayHaveArrived(new ConnectException("refused")));
        assertFalse(mayHaveArrived(new HttpConnectTimeoutException("too slow")));
        assertFalse(mayHaveArrived(new SSLHandshakeException("unknown certificate")));
        assertTrue(mayHaveArrived(new IOException("connection reset")));
    }

    private static boolean mayHaveArrived(IOException cause) {
        return HttpTransport.mayHaveArrived(new NoReplyException(Reason.CONNECTION, cause));
    }

    @Test
    void returnsReplyOfTheAttemptThatWorked() throws Exception {
        server.then(reply(503, ""), reply(429, ""));
        assertEquals("{\"allow\":true}", send(call("GET")).errorText());
        assertEquals(3, server.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH"})
    void neverResendsCreateAfterLostConnection(String method) {
        server.then(StubServer.drop());
        assertEquals(Reason.CONNECTION, failure(call(method), LONG).reason());
        assertEquals(1, server.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH"})
    void neverResendsCreateAfterCutReply(String method) {
        server.then(StubServer.cut());
        assertEquals(Reason.CONNECTION, failure(call(method), LONG).reason());
        assertEquals(1, server.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void resendsSafeCallAfterLostConnection(String method) throws Exception {
        server.then(StubServer.drop(), StubServer.cut());
        assertEquals(200, send(call(method)).status());
        assertEquals(3, server.requests().size());
    }

    @Test
    void sendsDecisionAgainAfterLostConnection() throws Exception {
        server.then(StubServer.drop());
        Route check = new Route("check", "POST", "/allowed", Resend.IF_FAILED);
        assertEquals(200, send(Call.of(check).withBody("{}")).status());
        assertEquals(2, server.requests().size());
    }

    /** The JDK repeats a GET once by itself when a connection closes without a reply. */
    @ParameterizedTest
    @CsvSource({"GET, 8", "PUT, 4", "DELETE, 4", "POST, 1"})
    void countsRequestsOnTheWireWhenServerAlwaysDrops(String method, int requests) {
        StubServer.Handler drop = StubServer.drop();
        server.then(drop, drop, drop, drop, drop, drop, drop, drop, drop, drop);
        assertEquals(Reason.CONNECTION, failure(call(method), LONG).reason());
        assertEquals(requests, server.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"key\":1}", ""})
    void createIsSentOnceEvenIfTheJdkIsToldToResendIt(String body) throws Exception {
        assertCreateIsSentOnce("-Djdk.httpclient.enableAllMethodRetry=true", body);
    }

    /** The JDK also reads this setting from a file, here in a copy of its directory. */
    @Test
    void createIsSentOnceEvenIfNetPropertiesTellsTheJdkToResendIt(@TempDir Path home)
            throws Exception {
        Path jdk = Path.of(System.getProperty("java.home"));
        Path conf = Files.createDirectory(home.resolve("conf"));
        Files.createSymbolicLink(home.resolve("lib"), jdk.resolve("lib"));
        Files.createSymbolicLink(conf.resolve("security"), jdk.resolve("conf/security"));
        Files.writeString(
                conf.resolve("net.properties"), "jdk.httpclient.enableAllMethodRetry=true");
        assertCreateIsSentOnce("-Djava.home=" + home, "{\"key\":1}");
    }

    private void assertCreateIsSentOnce(String option, String body) throws Exception {
        server.then(StubServer.drop());
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process =
                new ProcessBuilder(
                                java,
                                option,
                                "-cp",
                                System.getProperty("java.class.path"),
                                CreateOnce.class.getName(),
                                server.url(),
                                body)
                        .redirectErrorStream(true)
                        .start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), output);
        assertEquals("CONNECTION", output.strip());
        assertEquals(1, server.requests().size());
        assertEquals(body, server.requests().get(0).body());
    }

    static final class CreateOnce {
        public static void main(String[] args) {
            Endpoint endpoint = Endpoint.api("apiUrl", args[0], Secret.of("apiKey", KEY));
            try (HttpTransport transport = HttpTransport.create(Retries.DEFAULT, LOGGER, null)) {
                Call call = Call.of(route("POST"), "one");
                if (!args[1].isEmpty()) call = call.withBody(args[1]);
                System.out.println(transport.send(endpoint, call, LONG));
            } catch (NoReplyException e) {
                System.out.println(e.reason());
            }
        }
    }

    @Test
    void refusedConnectionFailsWithCause() throws Exception {
        server.close();
        NoReplyException failure = failure(call("POST"), LONG);
        assertEquals(Reason.CONNECTION, failure.reason());
        assertEquals("ConnectException", failure.failure().getClass().getSimpleName());
    }

    @Test
    void executorThatRefusesTasksFailsTheCall() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        pool.shutdown();
        HttpClient client = HttpClient.newBuilder().executor(pool).build();
        try (HttpTransport used = HttpTransport.using(NO_WAIT, LOGGER, client)) {
            NoReplyException failure =
                    assertThrows(
                            NoReplyException.class, () -> used.send(endpoint, call("POST"), LONG));
            assertEquals(Reason.CONNECTION, failure.reason());
            assertInstanceOf(RejectedExecutionException.class, failure.failure());
        }
    }

    @Test
    void waitsForRetryAfter() throws Exception {
        server.then(reply(429, "", "Retry-After: 1"));
        long took = millis(() -> send(call("POST")));
        assertTrue(took >= 1000 && took < 5000, took + " ms");
        assertEquals(2, server.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"61", "19", "99999999999999999999"})
    void doesNotWaitPastTheDeadlineOrAMinute(String retryAfter) throws Exception {
        server.then(reply(429, "", "Retry-After: " + retryAfter), reply(429, ""));
        Duration timeout = retryAfter.equals("61") ? Duration.ofMinutes(5) : Duration.ofSeconds(10);
        long start = System.nanoTime();
        Reply reply = transport.send(endpoint, call("GET"), timeout);
        assertTrue(System.nanoTime() - start < 5_000_000_000L);
        if (retryAfter.length() < 10) {
            assertEquals(429, reply.status());
            assertEquals(retryAfter, reply.retryAfter());
            assertEquals(1, server.requests().size());
        } else {
            // A value that is not a valid number counts as no value.
            assertEquals(200, reply.status());
        }
    }

    @Test
    void waitIsRandomUpToADoublingLimit() {
        Retries longest = new Retries(10, Duration.ofSeconds(5), nanos -> nanos);
        List<Long> waits = new ArrayList<>();
        for (int attempt = 1; attempt <= 10; attempt++) {
            waits.add(longest.waitAfter(attempt, null).toMillis());
        }
        assertEquals(
                List.of(200L, 400L, 800L, 1600L, 3200L, 5000L, 5000L, 5000L, 5000L, 5000L), waits);
        assertNull(longest.waitAfter(11, null));
        assertNull(longest.waitAfter(1, Duration.ofSeconds(61)));
        assertEquals(Duration.ofSeconds(60), longest.waitAfter(1, Duration.ofSeconds(60)));

        for (int i = 0; i < 1000; i++) {
            Duration wait = Retries.DEFAULT.waitAfter(1, null);
            assertTrue(!wait.isNegative() && wait.compareTo(Duration.ofMillis(200)) <= 0);
        }
        assertNull(Retries.DEFAULT.waitAfter(4, null));
    }

    // Interrupts

    private void assertInterruptStops(HttpTransport used, Call call) throws Exception {
        Thread caller = Thread.currentThread();
        Thread interrupter =
                new Thread(() -> {
                    while (server.requests().isEmpty()) Thread.onSpinWait();
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        return;
                    }
                    caller.interrupt();
                });
        interrupter.start();
        long start = System.nanoTime();
        NoReplyException failure =
                assertThrows(NoReplyException.class, () -> used.send(endpoint, call, LONG));
        assertTrue(Thread.interrupted(), "the interrupt flag is not set");
        assertEquals(Reason.INTERRUPTED, failure.reason());
        assertTrue(System.nanoTime() - start < 5_000_000_000L);
        interrupter.join();
        assertEquals(1, server.requests().size());
    }

    @Test
    void interruptStopsRequestAndClosesConnection() throws Exception {
        server.then(StubServer.silent());
        assertInterruptStops(transport, call("GET"));
        eventually(() -> server.openConnections() == 0);
    }

    @Test
    void interruptStopsWaitBeforeRetry() throws Exception {
        server.then(reply(503, "", "Retry-After: 15"));
        assertInterruptStops(transport, call("GET"));
    }

    @Test
    void interruptedThreadSendsNothing() {
        Thread.currentThread().interrupt();
        assertEquals(Reason.INTERRUPTED, failure(call("GET"), LONG).reason());
        assertTrue(Thread.interrupted());
        assertTrue(server.requests().isEmpty());
    }

    // The size of a reply

    @Test
    void cutsLongErrorBody() throws Exception {
        server.then(reply(400, "x".repeat(LimitedBody.MAX_ERROR + 1)));
        assertEquals(LimitedBody.MAX_ERROR, send(call("GET")).errorText().length());
        server.then(reply(400, "x".repeat(LimitedBody.MAX_ERROR)));
        assertEquals(LimitedBody.MAX_ERROR, send(call("GET")).errorText().length());
    }

    @Test
    void refusesEndlessReply() throws Exception {
        server.then((request, out) -> {
            out.write(StubServer.ascii("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n"));
            byte[] spaces = " ".repeat(1 << 16).getBytes();
            while (true) out.write(spaces);
        });
        Reply reply = send(call("GET"));
        JsonFormatException failure =
                assertThrows(JsonFormatException.class, () -> reply.read(in -> true));
        assertEquals("the body is longer than 67108864 bytes", failure.getMessage());
        eventually(() -> server.openConnections() == 0);
    }

    // Connections

    @Test
    void reusesConnection() throws Exception {
        for (int i = 0; i < 20; i++) send(call(i % 2 == 0 ? "GET" : "POST"));
        server.then(reply(404, "{}"));
        send(call("GET"));
        send(call("GET"));
        assertEquals(1, server.connections());
    }

    @Test
    void idleConnectionThatTheServerClosedDoesNotFailACreate() throws Exception {
        send(call("POST"));
        server.closeConnections();
        eventually(() -> server.openConnections() == 0);
        Thread.sleep(200);
        assertEquals(200, send(call("POST")).status());
        assertEquals(2, server.connections());
        assertEquals(2, server.requests().size());
    }

    @Test
    void sendsConcurrentCalls() throws Exception {
        // macOS refuses more than 128 connections that wait to be accepted.
        ExecutorService pool = Executors.newFixedThreadPool(100);
        try {
            List<Future<Reply>> replies = new ArrayList<>();
            for (int i = 0; i < 1000; i++) replies.add(pool.submit(() -> send(call("POST"))));
            for (Future<Reply> reply : replies) assertEquals(200, reply.get().status());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1000, server.requests().size());
        assertTrue(server.connections() <= 100, server.connections() + " connections");
    }

    // Proxies and TLS

    @Test
    void usesTheDefaultProxyOfTheJvm() throws Exception {
        ProxySelector before = ProxySelector.getDefault();
        try (StubServer proxy = new StubServer(reply(200, "{}"))) {
            URI address = URI.create(proxy.url());
            ProxySelector.setDefault(
                    ProxySelector.of(new InetSocketAddress("127.0.0.1", address.getPort())));
            Endpoint pdp =
                    Endpoint.pdp("pdpUrl", "http://pdp.invalid:7000", Secret.of("apiKey", KEY));
            try (HttpTransport used = HttpTransport.create(NO_WAIT, LOGGER, null)) {
                assertEquals(200, used.send(pdp, call("GET"), LONG).status());
            }
            assertEquals(
                    "GET http://pdp.invalid:7000/items/one HTTP/1.1",
                    proxy.requests().get(0).line());
        } finally {
            ProxySelector.setDefault(before);
        }
    }

    @Test
    void checksCertificatesAndAcceptsClientWithItsOwnTrust(@TempDir Path directory)
            throws Exception {
        SSLContext tls = TestTls.selfSigned(directory.resolve("keys.p12"));
        HttpsServer https = TestTls.server(tls);
        try {
            String url = "https://localhost:" + https.getAddress().getPort();
            Endpoint secure = Endpoint.pdp("pdpUrl", url, Secret.of("apiKey", KEY));
            NoReplyException failure =
                    assertThrows(
                            NoReplyException.class,
                            () -> transport.send(secure, call("POST"), LONG));
            assertInstanceOf(SSLHandshakeException.class, failure.failure());

            HttpClient trusting = HttpClient.newBuilder().sslContext(tls).build();
            try (HttpTransport used = HttpTransport.using(NO_WAIT, LOGGER, trusting)) {
                assertEquals(204, used.send(secure, call("POST"), LONG).status());
            }
            try (HttpTransport used = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
                assertEquals(204, used.send(secure, call("POST"), LONG).status());
            }
        } finally {
            https.stop(0);
        }
    }

    // Threads

    @Test
    void threadsDoNotKeepInheritableValuesOfTheCaller() throws Exception {
        AtomicInteger inherited = new AtomicInteger();
        InheritableThreadLocal<String> local =
                new InheritableThreadLocal<>() {
                    @Override
                    protected String childValue(String value) {
                        inherited.incrementAndGet();
                        return value;
                    }
                };
        local.set("data of one request");
        try {
            send(call("POST"));
        } finally {
            local.remove();
        }
        assertEquals(0, inherited.get());
    }

    // Closing

    private static Set<Thread> httpThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread ->
                        thread.getName().startsWith("permit-http")
                                || thread.getName().startsWith("HttpClient-"))
                .collect(Collectors.toSet());
    }

    @Test
    void closeFreesThreadsAndConnections() throws Exception {
        // Clients of other tests can keep threads until the garbage collector finds them.
        Set<Thread> others = httpThreads();
        HttpTransport.create(NO_WAIT, LOGGER, null).close();
        eventually(() -> others.containsAll(httpThreads()));
        for (int i = 0; i < 5; i++) {
            HttpTransport used = HttpTransport.create(NO_WAIT, LOGGER, null);
            used.send(endpoint, call("POST"), LONG);
            assertTrue(server.openConnections() > 0);
            assertFalse(others.containsAll(httpThreads()));
            used.close();
            used.close();
            eventually(() -> server.openConnections() == 0);
            eventually(() -> others.containsAll(httpThreads()));
        }
    }

    @Test
    void closingOneTransportLeavesAnotherOpen() throws Exception {
        HttpTransport other = HttpTransport.create(NO_WAIT, LOGGER, null);
        send(call("GET"));
        other.send(endpoint, call("GET"), LONG);
        other.close();
        eventually(() -> server.openConnections() == 1);
        assertEquals(200, send(call("GET")).status());
        assertEquals(2, server.connections());
    }

    private void assertCloseEndsCall(HttpTransport used, StubServer.Handler first)
            throws Exception {
        server.then(first);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<NoReplyException> failure =
                    pool.submit(() ->
                            assertThrows(
                                    NoReplyException.class,
                                    () -> used.send(endpoint, call("GET"), LONG)));
            eventually(() -> !server.requests().isEmpty());
            Thread.sleep(100);
            used.close();
            assertEquals(Reason.CLOSED, failure.get(5, TimeUnit.SECONDS).reason());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, server.requests().size());
    }

    @Test
    void closeEndsRequest() throws Exception {
        assertCloseEndsCall(transport, StubServer.silent());
    }

    @Test
    void closeEndsRequestOfClientOfTheApplication() throws Exception {
        HttpTransport used = HttpTransport.using(NO_WAIT, LOGGER, HttpClient.newHttpClient());
        assertCloseEndsCall(used, StubServer.silent());
        eventually(() -> server.openConnections() == 0);
    }

    @Test
    void closeEndsWaitBeforeRetry() throws Exception {
        assertCloseEndsCall(transport, reply(503, "", "Retry-After: 15"));
    }

    /** The JDK asks for a proxy after the check for a closed client, and before it sends. */
    @Test
    void closeWhileARequestStartsEndsTheCall() {
        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(
                new ProxySelector() {
                    @Override
                    public List<Proxy> select(URI uri) {
                        transport.close();
                        return List.of(Proxy.NO_PROXY);
                    }

                    @Override
                    public void connectFailed(URI uri, SocketAddress to, IOException e) {}
                });
        try {
            transport.close();
            transport = HttpTransport.create(NO_WAIT, LOGGER, null);
            assertEquals(Reason.CLOSED, failure(call("GET"), LONG).reason());
        } finally {
            ProxySelector.setDefault(before);
        }
        assertTrue(server.requests().isEmpty());
    }

    private void assertClosed(HttpTransport used) {
        NoReplyException failure =
                assertThrows(NoReplyException.class, () -> used.send(endpoint, call("GET"), LONG));
        assertEquals(Reason.CLOSED, failure.reason());
    }

    @Test
    void closedTransportRefusesCalls() {
        transport.close();
        assertEquals(Reason.CLOSED, failure(call("GET"), LONG).reason());
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void neverClosesClientOfTheApplication() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpTransport used = HttpTransport.using(NO_WAIT, LOGGER, client);
        assertEquals(200, used.send(endpoint, call("GET"), LONG).status());
        assertFalse(server.requests().get(0).headers().containsKey("Upgrade"));
        used.close();
        assertClosed(used);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(server.url()))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();
        assertEquals(
                200, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(1, server.connections());
    }

    // Shared connections

    @Test
    void viewsShareConnections() throws Exception {
        for (int i = 0; i < 3; i++) {
            try (HttpTransport view = transport.share().share()) {
                assertEquals(200, view.send(endpoint, call("GET"), LONG).status());
            }
        }
        assertEquals(200, send(call("GET")).status());
        assertEquals(1, server.connections());
    }

    @Test
    void closingAViewEndsItsRequest() throws Exception {
        assertCloseEndsCall(transport.share(), StubServer.silent());
        assertEquals(200, send(call("GET")).status());
    }

    @Test
    void closingAViewEndsItsWaitBeforeRetry() throws Exception {
        assertCloseEndsCall(transport.share(), reply(503, "", "Retry-After: 15"));
    }

    @Test
    void closingAViewLeavesCallsOfOthersAlone() throws Exception {
        HttpTransport view = transport.share();
        HttpTransport nested = view.share();
        server.then(
                StubServer.delayed(400, reply(200, "")), StubServer.delayed(400, reply(200, "")));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Reply> root = pool.submit(() -> send(call("GET")));
            Future<Reply> child = pool.submit(() -> nested.send(endpoint, call("GET"), LONG));
            eventually(() -> server.requests().size() == 2);
            view.close();
            assertEquals(200, root.get(5, TimeUnit.SECONDS).status());
            assertEquals(200, child.get(5, TimeUnit.SECONDS).status());
        } finally {
            pool.shutdownNow();
        }
        assertThrows(IllegalStateException.class, view::share);
        assertClosed(view);
    }

    @Test
    void closingTheRootEndsCallsOfViews() throws Exception {
        HttpTransport view = transport.share().share();
        server.then(StubServer.silent());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<NoReplyException> failure =
                    pool.submit(() ->
                            assertThrows(
                                    NoReplyException.class,
                                    () -> view.send(endpoint, call("GET"), LONG)));
            eventually(() -> !server.requests().isEmpty());
            transport.close();
            assertEquals(Reason.CLOSED, failure.get(5, TimeUnit.SECONDS).reason());
        } finally {
            pool.shutdownNow();
        }
        assertClosed(view);
        assertThrows(IllegalStateException.class, view::share);
    }

    // Logs

    @ParameterizedTest
    @EnumSource(LogLevel.class)
    void logsEachAttemptWithoutKeysHeadersOrBodies(LogLevel level) throws Exception {
        List<String> lines = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord entry) {
                        lines.add(entry.getMessage());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        handler.setLevel(Level.ALL);
        Logger logger = Logger.getLogger("io.permit.client");
        logger.addHandler(handler);
        logger.setLevel(level.level);
        try {
            server.then(reply(503, "body-canary"), StubServer.drop());
            Call call =
                    Call.of(route("PUT"), "key-canary")
                            .withQuery(new Query().add("q", "query-canary"))
                            .withBody("body-canary");
            send(call);
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(null);
        }
        if (level == LogLevel.INFO) {
            assertEquals(List.of(), lines);
            return;
        }
        assertEquals(3, lines.size(), lines.toString());
        String start = "operation PUT /items/{id}: ";
        assertTrue(
                lines.get(0).matches("\\Q" + start + "\\Estatus 503, attempt 1, \\d{1,4} ms"),
                lines.get(0));
        assertTrue(lines.get(1).startsWith(start + "CONNECTION "), lines.get(1));
        assertTrue(lines.get(2).startsWith(start + "status 200, attempt 3, "), lines.get(2));
        assertFalse(lines.toString().contains("canary"));
    }

    private enum LogLevel {
        INFO(Level.INFO),
        DEBUG(Level.FINE);

        private final Level level;

        LogLevel(Level level) {
            this.level = level;
        }
    }
}
