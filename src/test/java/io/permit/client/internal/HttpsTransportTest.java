package io.permit.client.internal;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.NoReplyException.Reason;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/** Calls to an https server that also offers HTTP/2, and calls through a proxy. */
@Timeout(60)
class HttpsTransportTest {
    private static final System.Logger LOGGER = System.getLogger("io.permit.client");
    private static final String KEY = "canary-canary-canary";
    private static final Duration LONG = Duration.ofSeconds(20);
    private static final Duration SHORT = Duration.ofMillis(400);
    private static final Retries NO_RETRY = new Retries(0, Duration.ZERO);
    private static final Retries NO_WAIT = new Retries(3, Duration.ZERO);
    private static final int CALLERS = 200;
    private static final int MAX_STREAMS = 100;

    /** Whether a client with an authenticator sends the API key. CI allows no skipped test. */
    private static final boolean KEEPS_KEY = Runtime.version().feature() >= 24;

    private static SSLContext tls;

    @BeforeAll
    static void createCertificate(@TempDir Path directory) throws Exception {
        tls = TestTls.selfSigned(directory.resolve("keys.p12"));
    }

    private static Endpoint api(String url) {
        return Endpoint.api("apiUrl", url, Secret.of("apiKey", KEY));
    }

    private static Call create() {
        return Call.of(new Route("create", "POST", "/items")).withBody("{}");
    }

    private static ProxySelector proxy(String url) {
        return ProxySelector.of(new InetSocketAddress("127.0.0.1", URI.create(url).getPort()));
    }

    @Test
    void manyCallersDoNotRunOutOfStreams() throws Exception {
        ScheduledExecutorService replies = Executors.newScheduledThreadPool(4);
        ExecutorService callers = Executors.newFixedThreadPool(CALLERS);
        AtomicInteger failed = new AtomicInteger();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) ->
                                        replies.schedule(
                                                () -> {
                                                    connection.reply(stream, 200, "{}");
                                                    return null;
                                                },
                                                5,
                                                TimeUnit.MILLISECONDS));
                HttpTransport transport = HttpTransport.create(NO_RETRY, LOGGER, tls)) {
            Endpoint endpoint = api(server.url());
            List<Future<?>> done = new ArrayList<>();
            for (int caller = 0; caller < CALLERS; caller++) {
                // The queue of connections that wait to be accepted is short on macOS.
                if (caller % 20 == 19) Thread.sleep(50);
                done.add(
                        callers.submit(() -> {
                            for (int i = 0; i < 20; i++) {
                                try {
                                    transport.send(endpoint, create(), LONG);
                                } catch (NoReplyException e) {
                                    failed.incrementAndGet();
                                }
                            }
                        }));
            }
            for (Future<?> caller : done) caller.get();
            int opened = server.connections();
            assertTrue(opened <= CALLERS, opened + " connections");
            transport.send(endpoint, create(), LONG);
            assertEquals(opened, server.connections());
        } finally {
            callers.shutdownNow();
            replies.shutdownNow();
        }
        assertEquals(0, failed.get());
    }

    @Test
    void clientOfTheApplicationUsesHttp1Too() throws Exception {
        List<Integer> streams = new CopyOnWriteArrayList<>();
        HttpClient client =
                HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_2).build();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> {
                                    streams.add(stream);
                                    connection.reply(stream, 200, "{}");
                                });
                HttpTransport transport = HttpTransport.using(NO_RETRY, LOGGER, client)) {
            transport.send(api(server.url()), create(), LONG);
        }
        assertEquals(List.of(Http2Server.HTTP_1), streams);
    }

    @Test
    void readAfterTheServerClosedIdleConnectionWorks() throws Exception {
        Call read = Call.of(new Route("list", "GET", "/items"));
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> connection.reply(stream, 200, "{}"));
                HttpTransport transport = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
            for (int i = 0; i < 30; i++) {
                assertEquals(200, transport.send(api(server.url()), read, LONG).status());
                server.closeConnections();
            }
        }
    }

    @Test
    void createAfterTheServerClosedIdleConnectionIsNeverSentTwice() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> {
                                    received.add(body);
                                    connection.reply(stream, 200, "{}");
                                });
                HttpTransport transport = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
            for (int i = 0; i < 30; i++) {
                Call call =
                        Call.of(new Route("create", "POST", "/items"))
                                .withBody(Integer.toString(i));
                try {
                    assertEquals(200, transport.send(api(server.url()), call, LONG).status());
                } catch (NoReplyException e) {
                    assertTrue(i > 0, "the first call has a new connection: " + e);
                    assertEquals(Reason.CONNECTION, e.reason());
                }
                server.closeConnections();
            }
        }
        assertEquals(new HashSet<>(received).size(), received.size(), received.toString());
    }

    @Test
    void callAfterTimeoutDoesNotUseTheSilentConnection() throws Exception {
        AtomicBoolean silent = new AtomicBoolean();
        AtomicInteger unanswered = new AtomicInteger();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> {
                                    if (connection.number == 1 && silent.get()) {
                                        unanswered.incrementAndGet();
                                    } else {
                                        connection.reply(stream, 200, "{}");
                                    }
                                });
                HttpTransport transport = HttpTransport.create(NO_RETRY, LOGGER, tls)) {
            Endpoint endpoint = api(server.url());
            transport.send(endpoint, create(), LONG);
            silent.set(true);
            NoReplyException failure =
                    assertThrows(
                            NoReplyException.class,
                            () -> transport.send(endpoint, create(), SHORT));
            assertEquals(Reason.TIMEOUT, failure.reason());
            assertEquals(200, transport.send(endpoint, create(), Duration.ofSeconds(5)).status());
            assertEquals(1, unanswered.get());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {Http2Server.INTERNAL_ERROR, Http2Server.CANCEL})
    void createIsNotSentAgainAfterReset(int code) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> {
                                    requests.incrementAndGet();
                                    connection.reset(stream, code);
                                });
                HttpTransport transport = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
            assertThrows(
                    NoReplyException.class,
                    () -> transport.send(api(server.url()), create(), LONG));
        }
        assertEquals(1, requests.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void createIsNotSentAgainAfterLostConnection(boolean goAway) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> {
                                    requests.incrementAndGet();
                                    // The server acted on this stream, and on none after it.
                                    if (goAway) connection.goAway(stream);
                                    connection.close();
                                });
                HttpTransport transport = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
            assertThrows(
                    NoReplyException.class,
                    () -> transport.send(api(server.url()), create(), LONG));
        }
        assertEquals(1, requests.get());
    }

    @Test
    void stalledBodyEndsAtTheTimeLimitAndCloseEndsTheConnection() throws Exception {
        try (Http2Server server =
                new Http2Server(
                        tls,
                        MAX_STREAMS,
                        (connection, stream, body) -> connection.headers(stream, 200))) {
            try (HttpTransport transport = HttpTransport.create(NO_WAIT, LOGGER, tls)) {
                long start = System.nanoTime();
                assertThrows(
                        NoReplyException.class,
                        () -> transport.send(api(server.url()), create(), SHORT));
                long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assertTrue(took >= 400 && took < 3000, took + " ms");
            }
            for (int i = 0; i < 200 && server.openConnections() > 0; i++) Thread.sleep(25);
            assertEquals(0, server.openConnections());
        }
    }

    @Test
    void onlyClosingTheRootEndsTheConnectionsToBothServers() throws Exception {
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> connection.reply(stream, 200, "{}"));
                StubServer pdp = new StubServer(reply(200, "{}"))) {
            try (HttpTransport transport = HttpTransport.create(NO_RETRY, LOGGER, tls)) {
                try (HttpTransport view = transport.share()) {
                    view.send(api(server.url()), create(), LONG);
                    Endpoint endpoint = Endpoint.pdp("pdpUrl", pdp.url(), Secret.of("apiKey", KEY));
                    view.send(endpoint, create(), LONG);
                }
                Thread.sleep(200);
                assertEquals(1, server.openConnections());
                assertEquals(1, pdp.openConnections());
            }
            for (int i = 0; i < 200 && server.openConnections() + pdp.openConnections() > 0; i++) {
                Thread.sleep(25);
            }
            assertEquals(0, server.openConnections());
            assertEquals(0, pdp.openConnections());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void closesWhenOnlyOneServerWasUsed(boolean pdp) throws Exception {
        try (StubServer server = new StubServer(reply(200, "{}"))) {
            Secret key = Secret.of("apiKey", KEY);
            Endpoint endpoint = pdp ? Endpoint.pdp("url", server.url(), key) : api(server.url());
            try (HttpTransport transport = HttpTransport.create(NO_RETRY, LOGGER, tls);
                    HttpTransport view = transport.share()) {
                view.send(endpoint, create(), LONG);
                assertEquals(1, server.openConnections());
            }
            for (int i = 0; i < 200 && server.openConnections() > 0; i++) Thread.sleep(25);
            assertEquals(0, server.openConnections());
        }
    }

    @Test
    void blockedApiConnectionsDoNotDelayPdp() throws Exception {
        int blocked = Math.max(4, Runtime.getRuntime().availableProcessors()) + 2;
        CountDownLatch checking = new CountDownLatch(4);
        CountDownLatch release = new CountDownLatch(1);
        SSLContext slow = SSLContext.getInstance("TLS");
        slow.init(null, new TrustManager[] {new SlowTrust(checking, release)}, null);
        ExecutorService callers = Executors.newFixedThreadPool(blocked);
        try (Http2Server server =
                        new Http2Server(
                                tls,
                                MAX_STREAMS,
                                (connection, stream, body) -> connection.reply(stream, 200, "{}"));
                StubServer pdp = new StubServer(reply(200, "{}"));
                HttpTransport transport = HttpTransport.create(NO_RETRY, LOGGER, slow)) {
            try {
                for (int i = 0; i < blocked; i++) {
                    callers.submit(() -> transport.send(api(server.url()), create(), LONG));
                }
                assertTrue(checking.await(10, TimeUnit.SECONDS));
                // Until every thread that can block has done so.
                Thread.sleep(500);
                Endpoint endpoint = Endpoint.pdp("pdpUrl", pdp.url(), Secret.of("apiKey", KEY));
                Reply reply =
                        assertDoesNotThrow(
                                () -> transport.send(endpoint, create(), Duration.ofSeconds(3)));
                assertEquals(200, reply.status());
            } finally {
                release.countDown();
            }
        } finally {
            callers.shutdownNow();
        }
    }

    /** Holds up the check of each certificate until it is released, then refuses it. */
    private static final class SlowTrust extends X509ExtendedTrustManager {
        private final CountDownLatch checking;
        private final CountDownLatch release;

        SlowTrust(CountDownLatch checking, CountDownLatch release) {
            this.checking = checking;
            this.release = release;
        }

        private void refuseLater() throws CertificateException {
            checking.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new CertificateException("refused by the test");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type, SSLEngine engine)
                throws CertificateException {
            refuseLater();
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type, Socket socket)
                throws CertificateException {
            refuseLater();
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type)
                throws CertificateException {
            refuseLater();
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type, SSLEngine engine) {}

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type, Socket socket) {}

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type) {}

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }

    // Proxies

    @ParameterizedTest
    @ValueSource(ints = {302, 401, 403, 407, 502})
    void proxyThatRefusesTheTunnelGetsNoKey(int status) throws Exception {
        try (StubServer proxy =
                new StubServer(reply(status, "{}", "Location: https://other.invalid/"))) {
            HttpClient client = HttpClient.newBuilder().proxy(proxy(proxy.url())).build();
            try (HttpTransport transport = HttpTransport.using(NO_WAIT, LOGGER, client)) {
                NoReplyException failure =
                        assertThrows(
                                NoReplyException.class,
                                () -> transport.send(api("https://api.invalid"), create(), LONG));
                assertEquals(
                        status == 407 ? Reason.PROXY_PASSWORD : Reason.CONNECTION,
                        failure.reason());
            }
            assertEquals(1, proxy.requests().size());
            StubServer.Request request = proxy.requests().get(0);
            assertEquals("CONNECT api.invalid:443 HTTP/1.1", request.line());
            assertFalse(request.toString().contains(KEY), "the proxy got the API key");
        }
    }

    @Test
    void proxyPasswordIsAlsoMissingForPlainHttp() throws Exception {
        try (StubServer proxy = new StubServer(reply(407, "{\"detail\":\"no\"}"))) {
            HttpClient client = HttpClient.newBuilder().proxy(proxy(proxy.url())).build();
            Endpoint pdp = Endpoint.pdp("pdpUrl", "http://pdp.invalid", Secret.of("apiKey", KEY));
            try (HttpTransport transport = HttpTransport.using(NO_WAIT, LOGGER, client)) {
                NoReplyException failure =
                        assertThrows(
                                NoReplyException.class, () -> transport.send(pdp, create(), LONG));
                assertEquals(Reason.PROXY_PASSWORD, failure.reason());
            }
            assertEquals(1, proxy.requests().size());
        }
    }

    /** The JDK reads the property once, so this needs a JVM of its own. */
    @Test
    void tunnelGetsThePasswordAndNotTheKey() throws Exception {
        try (StubServer proxy =
                new StubServer((request, out) ->
                        (request.headers().containsKey("proxy-authorization")
                                        ? reply(502, "")
                                        : reply(407, "", "Proxy-Authenticate: Basic realm=\"p\""))
                                .handle(request, out))) {
            Process process =
                    new ProcessBuilder(
                                    Path.of(System.getProperty("java.home"), "bin", "java")
                                            .toString(),
                                    "-Djdk.http.auth.tunneling.disabledSchemes=",
                                    "-cp",
                                    System.getProperty("java.class.path"),
                                    Tunnel.class.getName(),
                                    proxy.url())
                            .redirectErrorStream(true)
                            .start();
            String output = new String(process.getInputStream().readAllBytes());
            assertEquals(0, process.waitFor(), output);
            assertEquals(KEEPS_KEY ? "CONNECTION" : "refused", output.strip());
            assertEquals(KEEPS_KEY ? 2 : 0, proxy.requests().size());
            if (KEEPS_KEY) {
                assertTrue(proxy.requests().get(1).headers().containsKey("proxy-authorization"));
            }
            assertFalse(proxy.requests().toString().contains(KEY), "the proxy got the API key");
        }
    }

    static final class Tunnel {
        public static void main(String[] args) {
            HttpClient client = withPassword(args[0]);
            try (HttpTransport transport = HttpTransport.using(NO_WAIT, LOGGER, client)) {
                transport.send(api("https://api.invalid"), create(), LONG);
            } catch (NoReplyException e) {
                System.out.println(e.reason());
            } catch (IllegalArgumentException e) {
                System.out.println("refused");
            }
        }
    }

    private static HttpClient withPassword(String proxyUrl) {
        Authenticator authenticator =
                new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return new PasswordAuthentication("proxy", "password".toCharArray());
                    }
                };
        return HttpClient.newBuilder().proxy(proxy(proxyUrl)).authenticator(authenticator).build();
    }

    @Test
    void sendsTheKeyThroughProxyWithPasswordOrRefusesTheClient() throws Exception {
        try (StubServer proxy =
                new StubServer((request, out) ->
                        (request.headers().containsKey("proxy-authorization")
                                        ? reply(200, "{}")
                                        : reply(407, "", "Proxy-Authenticate: Basic realm=\"p\""))
                                .handle(request, out))) {
            HttpClient client = withPassword(proxy.url());
            if (!KEEPS_KEY) {
                String message =
                        assertThrows(
                                        IllegalArgumentException.class,
                                        () -> HttpTransport.using(NO_WAIT, LOGGER, client))
                                .getMessage();
                assertTrue(message.contains("a later Java, such as 25"), message);
                assertTrue(message.contains("a proxy that needs no password"), message);
                return;
            }
            try (HttpTransport transport = HttpTransport.using(NO_WAIT, LOGGER, client)) {
                Reply reply = transport.send(api("http://api.invalid"), create(), LONG);
                assertEquals(200, reply.status());
            }
            assertEquals(2, proxy.requests().size());
            assertEquals("Bearer " + KEY, proxy.requests().get(1).headers().get("authorization"));
        }
    }

    /** The reason for the refusal. If this fails, the JDK changed, and so must the check. */
    @Test
    void oldJdkDropsTheKeyOfClientWithAuthenticator() throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://api.invalid/"))
                        .header("Authorization", "Bearer " + KEY)
                        .build();
        try (StubServer proxy = new StubServer(reply(200, "{}"))) {
            HttpClient without = HttpClient.newBuilder().proxy(proxy(proxy.url())).build();
            without.send(request, HttpResponse.BodyHandlers.discarding());
            withPassword(proxy.url()).send(request, HttpResponse.BodyHandlers.discarding());
            assertEquals("Bearer " + KEY, proxy.requests().get(0).headers().get("authorization"));
            assertEquals(KEEPS_KEY, proxy.requests().get(1).headers().containsKey("authorization"));
        }
    }
}
