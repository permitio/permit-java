package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.Call;
import io.permit.client.internal.Endpoint;
import io.permit.client.internal.HttpTransport;
import io.permit.client.internal.Query;
import io.permit.client.internal.Retries;
import io.permit.client.internal.Route;
import io.permit.client.internal.Secret;
import io.permit.client.internal.StubServer;
import io.permit.client.internal.json.JsonInput;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@Timeout(60)
class CallerTest {
    private static final System.Logger LOGGER = System.getLogger("io.permit.client");
    private static final Call CALL =
            Call.of(new Route("get_item", "GET", "/items/{id}"), "key-canary");

    private StubServer server;
    private HttpTransport transport;
    private Endpoint endpoint;
    private Caller caller;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(StubServer.reply(200, "\"text\""));
        transport = HttpTransport.create(new Retries(0, Duration.ZERO), LOGGER, null);
        endpoint =
                Endpoint.api("apiUrl", server.url(), Secret.of("apiKey", "canary-canary-canary"));
        caller = caller(Duration.ofSeconds(30));
    }

    private Caller caller(Duration timeout) {
        return new Caller(transport, endpoint, timeout, ScopeSource.ofKey(endpoint));
    }

    @AfterEach
    void stop() throws IOException {
        transport.close();
        server.close();
    }

    private <T extends PermitException> T failure(Class<T> type, Call call) {
        T failure = assertThrows(type, () -> caller.call(call, JsonInput::string));
        assertEquals("get_item", failure.operation());
        assertFalse(failure.toString().contains("canary"), failure.toString());
        return failure;
    }

    @Test
    void returnsValue() {
        assertEquals("text", caller.call(CALL, JsonInput::string));
    }

    @Test
    void ignoresBodyOfReplyWithoutValue() {
        server.then(StubServer.reply(200, ""), StubServer.reply(200, "not JSON"));
        caller.run(CALL);
        caller.run(CALL);
        assertEquals(2, server.requests().size());
    }

    @Test
    void mapsErrorStatus() {
        server.then(StubServer.reply(429, "{}", "Retry-After: 7", "X-Request-ID: request-1"));
        RateLimitedException failure = failure(RateLimitedException.class, CALL);
        assertEquals(Duration.ofSeconds(7), failure.retryAfter());
        assertEquals("request-1", failure.requestId());
    }

    @Test
    void mapsUnusableBody() {
        server.then(StubServer.reply(200, "<html>canary</html>", "X-Request-ID: request-1"));
        UnexpectedResponseException failure = failure(UnexpectedResponseException.class, CALL);
        assertEquals(200, failure.status());
        assertEquals("request-1", failure.requestId());
        assertTrue(failure.getMessage().contains("the reply is not valid JSON"));
    }

    /** Every text that a public exception gives, with its causes. */
    private static String everything(Throwable failure) {
        StringWriter text = new StringWriter();
        failure.printStackTrace(new PrintWriter(text));
        if (failure instanceof PermitApiException api) {
            text.append(api.code() + "\n" + api.detail() + "\n" + api.requestId() + "\n");
        }
        if (failure instanceof ValidationException validation) {
            text.append(validation.errors().toString());
        }
        return text.toString();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"detail\":\"bad value s3cr\\\"et/1 here\"}",
                "{\"detail\":\"bad value {\\\"secret\\\": \\\"is s3cr\\\\\\\"et/1\\\"}\"}",
                "{\"detail\":\"GET /x?secret=s3cr%22et%2F1\"}",
                "{\"title\":\"s3cr\\\"et/1\",\"error_code\":\"s3cr\\\"et/1\",\"id\":\"s3cr\\\"et/1\"}",
                "{\"detail\":[{\"loc\":[\"body\",\"s3cr\\\"et/1\"],\"msg\":\"s3cr\\\"et/1\","
                        + "\"type\":\"s3cr\\\"et/1\"}]}"
            })
    void hidesSecretsOfTheCallInAnErrorReply(String body) {
        server.then(StubServer.reply(422, body, "X-Request-ID: s3cr\"et/1"));
        Call call = CALL.withSecrets(List.of("s3cr\"et/1", "")).withBody("{}");
        String text = everything(failure(ValidationException.class, call));
        assertFalse(text.contains("s3cr"), text);
        assertTrue(text.contains(Secret.MARKER), text);
    }

    @Test
    void hidesAShortSecretAndOneInsideAnother() {
        server.then(StubServer.reply(400, "{\"detail\":\"pw7 and pw7-longer, but not pw8\"}"));
        PermitApiException failure =
                failure(
                        PermitApiException.class,
                        CALL.withSecrets(List.of("", "pw7", "pw7-longer")));
        assertEquals("[REDACTED] and [REDACTED], but not pw8", failure.detail());
    }

    @Test
    void hidesSecretsOfTheCallInAReplyThatItCannotUse() {
        server.then(StubServer.reply(200, "{\"s3cret-1\": nope}", "X-Request-ID: s3cret-1"));
        UnexpectedResponseException failure =
                assertThrows(
                        UnexpectedResponseException.class,
                        () ->
                                caller.call(
                                        CALL.withSecrets(List.of("s3cret-1")),
                                        in -> {
                                            in.beginObject("Item");
                                            in.nextName();
                                            in.skip();
                                            in.endObject();
                                            return true;
                                        }));
        assertFalse(everything(failure).contains("s3cret-1"), everything(failure));
        assertEquals(Secret.MARKER, failure.requestId());
    }

    @Test
    void sendsABearerTokenInPlaceOfTheApiKeyAndHidesIt() {
        server.then(StubServer.reply(403, "{\"detail\":\"token user-token-1 is not valid\"}"));
        Call call = CALL.withBearer("token", "user-token-1").withHeaders(Map.of("X-Other", "1"));
        String text = everything(failure(ForbiddenException.class, call));
        assertFalse(text.contains("user-token-1"), text);
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(server.requests().get(0).headers());
        assertEquals("Bearer user-token-1", headers.get("Authorization"));
    }

    @Test
    void refusesABearerTokenThatAHeaderCannotHoldWithoutQuotingIt() {
        String message =
                assertThrows(
                                IllegalArgumentException.class,
                                () -> CALL.withBearer("token", "user-token\n1"))
                        .getMessage();
        assertTrue(message.startsWith("token "), message);
        assertFalse(message.contains("user-token"), message);
    }

    @Test
    void keepsSecretsInEveryCopyAndOutOfItsText() {
        Route facts = new Route("create_user", "POST", "/v2/facts/{proj_id}/{env_id}/users");
        Call first =
                Call.inScope(facts)
                        .withSecrets(List.of("s3cret-1"))
                        .withBearer("token", "user-token-1")
                        .withQuery(new Query().add("q", "s3cret-1"))
                        .withBody("s3cret-1")
                        .withSyncWait(Duration.ofSeconds(1));
        Set<String> secrets = Set.of("s3cret-1", "user-token-1");
        for (Call call :
                List.of(
                        first,
                        first.withHeaders(Map.of("X", "s3cret-1")),
                        first.withScope(List.of("p", "e")),
                        first.throughPdp())) {
            assertEquals(secrets, call.secrets());
            assertEquals("Call[create_user]", call.toString());
        }
    }

    @Test
    void mapsLostConnection() {
        server.then(StubServer.drop(), StubServer.drop());
        PermitConnectionException failure = failure(PermitConnectionException.class, CALL);
        assertEquals(PermitConnectionException.class, failure.getClass());
        assertTrue(failure.getMessage().contains("no reply from the Permit API"));
    }

    @Test
    void mapsTimeoutWithTheWholeLimit() {
        server.then(StubServer.silent());
        caller = caller(Duration.ofMillis(100));
        PermitTimeoutException failure =
                failure(PermitTimeoutException.class, CALL.withSyncWait(Duration.ofMillis(200)));
        assertTrue(failure.getMessage().contains("within 300 ms"), failure.getMessage());
    }

    @Test
    void mapsInterrupt() {
        Thread.currentThread().interrupt();
        PermitConnectionException failure = failure(PermitConnectionException.class, CALL);
        assertTrue(Thread.interrupted());
        assertTrue(failure.getMessage().contains("the thread was interrupted"));
    }

    @Test
    void mapsClose() throws Exception {
        server.then(StubServer.silent());
        CompletableFuture<Void> call = CompletableFuture.runAsync(() -> caller.run(CALL));
        while (server.requests().isEmpty()) Thread.sleep(10);
        transport.close();
        Throwable failure = assertThrows(CompletionException.class, call::join).getCause();
        assertEquals(PermitConnectionException.class, failure.getClass());
        assertTrue(failure.getMessage().contains("the client was closed"));
    }

    // A delete that is sent again

    private static final Call DELETE =
            Call.of(new Route("delete_item", "DELETE", "/items/{id}"), "one");
    private static final StubServer.Handler GONE =
            StubServer.reply(404, "{\"error_code\": \"NOT_FOUND\", \"message\": \"No item\"}");

    private void runWithRetries(Call call, StubServer.Handler... replies) {
        runWithRetries(HttpClient.newHttpClient(), call, replies);
    }

    private void runWithRetries(HttpClient client, Call call, StubServer.Handler... replies) {
        server.then(replies);
        Retries retries = new Retries(3, Duration.ZERO);
        try (HttpTransport retrying = HttpTransport.using(retries, LOGGER, client)) {
            new Caller(retrying, endpoint, Duration.ofSeconds(30), ScopeSource.ofKey(endpoint))
                    .run(call);
        }
    }

    private static Stream<Named<StubServer.Handler>> unclearFailures() {
        return Stream.of(
                Named.of("status 500", StubServer.reply(500, "")),
                Named.of("status 502", StubServer.reply(502, "")),
                Named.of("status 503", StubServer.reply(503, "")),
                Named.of("status 504", StubServer.reply(504, "")),
                Named.of("no reply", StubServer.drop()),
                Named.of("a part of a reply", StubServer.cut()));
    }

    @ParameterizedTest
    @MethodSource("unclearFailures")
    void deleteSucceedsIfAnEarlierRequestCanHaveDoneIt(StubServer.Handler first) {
        runWithRetries(DELETE, first, GONE);
        assertEquals(2, server.requests().size());
    }

    @Test
    void deleteRemembersAnUnclearFailureBeforeARefusal() {
        runWithRetries(DELETE, StubServer.reply(503, ""), StubServer.reply(429, ""), GONE);
        assertEquals(3, server.requests().size());
    }

    @Test
    void deleteThrowsIfTheFirstReplySaysThatTheObjectIsMissing() {
        assertThrows(NotFoundException.class, () -> runWithRetries(DELETE, GONE));
        assertEquals(1, server.requests().size());
    }

    @Test
    void deleteThrowsIfTheServerOnlyRefusedEarlierRequests() {
        StubServer.Handler refused = StubServer.reply(429, "");
        assertThrows(NotFoundException.class, () -> runWithRetries(DELETE, refused, refused, GONE));
        assertEquals(3, server.requests().size());
    }

    @Test
    void deleteThrowsIfNoEarlierRequestReachedTheServer() throws IOException {
        InetSocketAddress nobody;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            nobody = new InetSocketAddress(socket.getInetAddress(), socket.getLocalPort());
        }
        AtomicInteger requests = new AtomicInteger();
        ProxySelector unreachableAtFirst =
                new ProxySelector() {
                    @Override
                    public List<Proxy> select(URI uri) {
                        boolean first = requests.getAndIncrement() == 0;
                        return List.of(first ? new Proxy(Proxy.Type.HTTP, nobody) : Proxy.NO_PROXY);
                    }

                    @Override
                    public void connectFailed(URI uri, SocketAddress address, IOException e) {}
                };
        HttpClient client = HttpClient.newBuilder().proxy(unreachableAtFirst).build();
        assertThrows(NotFoundException.class, () -> runWithRetries(client, DELETE, GONE));
        assertTrue(requests.get() > 1, "the first request went to the server");
        assertEquals(1, server.requests().size());
    }

    @Test
    void deleteThrowsIfTheExecutorRefusedTheEarlierRequest() {
        AtomicInteger tasks = new AtomicInteger();
        Executor fullAtFirst =
                task -> {
                    if (tasks.getAndIncrement() == 0) throw new RejectedExecutionException("full");
                    ForkJoinPool.commonPool().execute(task);
                };
        HttpClient client = HttpClient.newBuilder().executor(fullAtFirst).build();
        assertThrows(NotFoundException.class, () -> runWithRetries(client, DELETE, GONE));
        assertEquals(1, server.requests().size());
    }

    /** A load balancer, a gateway or a server without this path answers like this. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "<html>404 Not Found</html>",
                "{}",
                "{\"message\": \"no Route matched with those values\"}",
                "{\"message\": \"Not Found\"}",
                "{\"error_code\": \"ROUTE_NOT_FOUND\", \"message\": \"No route\"}",
                "{\"detail\": \"Not Found\"}"
            })
    void deleteThrowsIfThe404IsNotFromTheApi(String body) {
        StubServer.Handler notFound = StubServer.reply(404, body);
        assertThrows(
                NotFoundException.class,
                () -> runWithRetries(DELETE, StubServer.reply(503, ""), notFound));
        assertEquals(2, server.requests().size());
    }

    /** The 404 can be about another part of the body. */
    @Test
    void removalNamedInTheBodyThrows() {
        assertThrows(
                NotFoundException.class,
                () -> runWithRetries(DELETE.withBody("{}"), StubServer.reply(503, ""), GONE));
    }

    @Test
    void onlyADeleteSucceedsWithoutTheObject() {
        assertThrows(
                NotFoundException.class,
                () -> runWithRetries(CALL, StubServer.reply(503, ""), GONE));
    }

    /** The JDK quotes a status line that it cannot read. */
    @ParameterizedTest
    @ValueSource(strings = {"\u001b[31mred", "a\u0085b", "a\u000bb", "a\u0000b"})
    void aReplyCannotPutControlCharactersIntoACause(String line) {
        server.then((request, out) -> {
            out.write((line + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            return false;
        });
        String text = everything(failure(PermitConnectionException.class, CALL));
        assertTrue(text.contains("status line"), text);
        assertFalse(
                text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t'),
                text);
    }
}
