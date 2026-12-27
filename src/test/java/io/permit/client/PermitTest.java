package io.permit.client;

import static io.permit.client.internal.StubServer.delayed;
import static io.permit.client.internal.StubServer.drop;
import static io.permit.client.internal.StubServer.reply;
import static io.permit.client.internal.StubServer.silent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpsServer;

import io.permit.client.internal.Call;
import io.permit.client.internal.Endpoint;
import io.permit.client.internal.HttpTransport;
import io.permit.client.internal.Query;
import io.permit.client.internal.Retries;
import io.permit.client.internal.Route;
import io.permit.client.internal.Secret;
import io.permit.client.internal.StubServer;
import io.permit.client.internal.TestTls;
import io.permit.client.internal.json.JsonInput;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import javax.net.ssl.SSLContext;

@Timeout(60)
class PermitTest {
    private static final String KEY = "canary-canary-canary";
    private static final String SCOPE =
            "{\"organization_id\":\"o\",\"project_id\":\"p\",\"environment_id\":\"e\"}";
    private static final String LOOKUP = "GET /v2/api-key/scope HTTP/1.1";
    private static final Route ITEM =
            new Route("get_item", "GET", "/v2/{proj_id}/{env_id}/items/{item_id}");
    private static final Call ITEMS =
            Call.inScope(new Route("list_items", "GET", "/v2/{proj_id}/{env_id}/items"));
    private static final Call ENVIRONMENTS =
            Call.inScope(new Route("list_environments", "GET", "/v2/projects/{proj_id}/envs"));

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        permit = builder().build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private Permit.Builder builder() {
        return Permit.builder()
                .environment(name -> null)
                .apiKey(KEY)
                .apiUrl(server.url())
                .pdpUrl(server.url())
                .retry(RetryPolicy.none());
    }

    private static void getItem(Permit client) {
        client.api().run(Call.inScope(ITEM, "i"));
    }

    private List<String> lines() {
        return server.requests().stream().map(StubServer.Request::line).toList();
    }

    private static void eventually(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) Thread.sleep(25);
        assertTrue(condition.getAsBoolean());
    }

    private static Throwable failureOf(CompletableFuture<?> call) {
        return assertThrows(CompletionException.class, call::join).getCause();
    }

    // Configuration

    @Test
    void usesDefaultsWithoutSendingAnything() {
        try (Permit client = Permit.builder().environment(name -> null).apiKey(KEY).build()) {
            assertEquals(
                    "Permit[API https://api.permit.io, PDP http://localhost:7766]",
                    client.toString());
        }
        assertTrue(server.requests().isEmpty());
        assertEquals(3, RetryPolicy.DEFAULT.maxRetries());
        assertEquals(Duration.ofSeconds(5), RetryPolicy.DEFAULT.maxBackoff());
    }

    @Test
    void readsVariablesThatTheBuilderDoesNotSet() {
        Map<String, String> variables =
                Map.of(
                        "PERMIT_API_KEY", KEY,
                        "PERMIT_API_URL", "https://api.example.com",
                        "PERMIT_PDP_URL", "http://pdp.example.com:7000");
        try (Permit client = Permit.builder().environment(variables::get).build()) {
            assertEquals(
                    "Permit[API https://api.example.com, PDP http://pdp.example.com:7000]",
                    client.toString());
        }
        try (Permit client =
                Permit.builder()
                        .environment(variables::get)
                        .apiUrl("https://other.example.com")
                        .pdpUrl("http://localhost:1")
                        .build()) {
            assertEquals(
                    "Permit[API https://other.example.com, PDP http://localhost:1]",
                    client.toString());
        }
    }

    @Test
    void emptyVariableIsNotSetAndEmptyOptionIsAnError() {
        Permit.Builder empty = Permit.builder().environment(name -> "");
        String message = assertThrows(IllegalArgumentException.class, empty::build).getMessage();
        assertTrue(message.contains("PERMIT_API_KEY"), message);
        try (Permit client = empty.apiKey(KEY).build()) {
            assertTrue(client.toString().contains("https://api.permit.io"));
        }
        assertRefused("apiKey", builder().apiKey(""));
        assertRefused("apiUrl", builder().apiUrl(""));
        assertRefused("pdpUrl", builder().pdpUrl(""));
    }

    @Test
    void errorsNameTheSettingAndHideTheKey() {
        assertRefused("apiKey", builder().apiKey(KEY + " x"));
        assertRefused("apiUrl", builder().apiUrl("http://?" + KEY));
        assertRefused("pdpUrl", builder().pdpUrl("http://"));
        assertRefused(
                "PERMIT_API_KEY",
                Permit.builder().environment(Map.of("PERMIT_API_KEY", "\n")::get));
        assertRefused(
                "PERMIT_PDP_URL",
                Permit.builder().environment(Map.of("PERMIT_PDP_URL", "x")::get).apiKey(KEY));
        for (String url : List.of(" ", "http://pdp:7766\n", "http://pdp:7766/ ")) {
            String message =
                    assertRefused(
                            "PERMIT_PDP_URL",
                            Permit.builder()
                                    .environment(Map.of("PERMIT_PDP_URL", url)::get)
                                    .apiKey(KEY));
            assertTrue(message.contains("spaces and line breaks"), message);
        }
        assertRefused("project", builder().scope("a/b", null));
        assertRefused("environment", builder().scope("a", ".."));
    }

    private static String assertRefused(String setting, Permit.Builder builder) {
        String message = assertThrows(IllegalArgumentException.class, builder::build).getMessage();
        assertTrue(message.startsWith(setting + " "), message);
        assertFalse(message.contains(KEY), message);
        return message;
    }

    @Test
    void refusesUselessLimits() {
        for (Duration value : List.of(Duration.ZERO, Duration.ofSeconds(-1))) {
            assertThrows(IllegalArgumentException.class, () -> builder().timeout(value));
            assertThrows(IllegalArgumentException.class, () -> builder().apiTimeout(value));
            assertThrows(IllegalArgumentException.class, () -> builder().pdpTimeout(value));
            assertThrows(IllegalArgumentException.class, () -> permit.withTimeout(value));
        }
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.of(-1, Duration.ZERO));
        assertThrows(
                IllegalArgumentException.class, () -> RetryPolicy.of(1, Duration.ofMillis(-1)));
        Duration forever = Duration.ofSeconds(Long.MAX_VALUE);
        assertEquals(Duration.ofHours(1), RetryPolicy.of(1, forever).maxBackoff());
        server.then(reply(200, SCOPE));
        try (Permit client = builder().timeout(forever).build()) {
            getItem(client);
        }
        server.then(reply(200, SCOPE));
        try (Permit client = builder().timeout(forever).build()) {
            client.getScope();
        }
    }

    @Test
    void timeoutsApplyToTheirOwnServerInAnyOrder() {
        Duration small = Duration.ofMillis(150);
        Duration large = Duration.ofSeconds(20);
        Call call = Call.of(new Route("x", "GET", "/x"));
        List<Permit> clients = new ArrayList<>();
        clients.add(builder().apiTimeout(small).timeout(large).build());
        clients.add(builder().timeout(small).pdpTimeout(large).build());
        for (Permit client : clients) {
            try (client) {
                server.then(silent(), delayed(300, reply(200, "")));
                assertThrows(PermitTimeoutException.class, () -> client.api().run(call));
                client.pdp().run(call);
            }
        }
        try (Permit client = builder().apiTimeout(large).pdpTimeout(small).build()) {
            server.then(silent(), delayed(300, reply(200, "")));
            assertThrows(PermitTimeoutException.class, () -> client.pdp().run(call));
            client.api().run(call);
        }
    }

    @Test
    void viewWithAnotherTimeoutKeepsTheScope() {
        server.then(reply(200, SCOPE));
        getItem(permit);
        Permit hurried = permit.withTimeout(Duration.ofMillis(150));
        server.then(silent(), silent());
        assertThrows(PermitTimeoutException.class, () -> getItem(hurried));
        Call call = Call.of(new Route("x", "GET", "/x"));
        assertThrows(PermitTimeoutException.class, () -> hurried.pdp().run(call));
        assertEquals(1, lines().stream().filter(LOOKUP::equals).count());
    }

    @Test
    void retriesAsThePolicySays() {
        try (Permit client = builder().retry(RetryPolicy.of(2, Duration.ZERO)).build()) {
            server.then(reply(503, ""), reply(503, ""), reply(503, ""));
            Call call = Call.of(new Route("x", "GET", "/x"));
            assertThrows(ServerException.class, () -> client.api().run(call));
        }
        assertEquals(3, server.requests().size());
    }

    @Test
    void usesTheHttpClientOfTheApplicationAndLeavesItOpen() {
        HttpClient http = HttpClient.newHttpClient();
        for (int i = 0; i < 2; i++) {
            try (Permit client = builder().httpClient(http).scope("p", "e").build()) {
                getItem(client);
            }
        }
        assertEquals(1, server.connections());
    }

    @Test
    void proxyThatNeedsPasswordIsNotTakenForPermit() throws Exception {
        try (StubServer proxy = new StubServer(reply(407, "{\"detail\":\"no\"}"))) {
            ProxySelector selector =
                    ProxySelector.of(
                            new InetSocketAddress("127.0.0.1", URI.create(proxy.url()).getPort()));
            HttpClient http = HttpClient.newBuilder().proxy(selector).build();
            try (Permit client = builder().apiUrl("https://api.invalid").httpClient(http).build()) {
                PermitConnectionException error =
                        assertThrows(
                                PermitConnectionException.class,
                                () -> client.api().run(Call.of(new Route("x", "GET", "/x"))));
                assertEquals(
                        "x: a proxy asked for a password (status 407, see"
                                + " Permit.Builder.httpClient) before the Permit API at"
                                + " https://api.invalid replied",
                        error.getMessage());
            }
        }
    }

    @Test
    void trustsTheGivenTlsSettings(@TempDir Path directory) throws Exception {
        SSLContext tls = TestTls.selfSigned(directory.resolve("keys.p12"));
        assertThrows(
                IllegalArgumentException.class,
                () -> builder().sslContext(tls).httpClient(HttpClient.newHttpClient()).build());
        HttpsServer https = TestTls.server(tls);
        try {
            String url = "https://localhost:" + https.getAddress().getPort();
            Call call = Call.of(new Route("x", "GET", "/x"));
            try (Permit client = builder().pdpUrl(url).sslContext(tls).build()) {
                client.pdp().run(call);
            }
            try (Permit client = builder().pdpUrl(url).build()) {
                assertThrows(PermitConnectionException.class, () -> client.pdp().run(call));
            }
        } finally {
            https.stop(0);
        }
    }

    // Logging

    static class Lines implements System.Logger {
        private final List<String> lines = new CopyOnWriteArrayList<>();

        List<String> lines() {
            return lines;
        }

        @Override
        public String getName() {
            return "lines";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String text, Throwable thrown) {
            lines.add(level + " " + text);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... values) {
            String text =
                    values == null || values.length == 0
                            ? format
                            : MessageFormat.format(format, values);
            lines.add(level + " " + text);
        }
    }

    @Test
    void logsToTheGivenLogger() {
        Lines log = new Lines();
        try (Permit client = builder().logger(log).scope("p", "e").build()) {
            getItem(client);
        }
        assertEquals(1, log.lines.size());
        assertTrue(
                log.lines.get(0).startsWith("DEBUG get_item GET /v2/{proj_id}/{env_id}/items/"),
                log.lines.get(0));
    }

    @Test
    void warnsOnceAboutAnApiUrlWithoutEncryption() {
        Lines log = new Lines();
        try (Permit client =
                builder().logger(log).apiUrl("http://api.example.com/hidden").build()) {
            client.withScope("p", "e").withTimeout(Duration.ofSeconds(1)).close();
        }
        assertEquals(
                List.of(
                        "WARNING The API URL http://api.example.com uses http, so the API key is"
                                + " sent without encryption"),
                log.lines);
    }

    // Scope

    @Test
    void looksUpTheScopeOfTheKeyOnce() {
        server.then(reply(200, SCOPE));
        getItem(permit);
        getItem(permit);
        assertEquals(new Scope("p", "e"), permit.getScope());
        String item = "GET /v2/p/e/items/i HTTP/1.1";
        assertEquals(List.of(LOOKUP, item, item), lines());
    }

    @Test
    void sendsNoLookupForAGivenScope() {
        Permit view = permit.withScope("other project", "staging");
        getItem(view);
        assertEquals(new Scope("other project", "staging"), view.getScope());
        try (Permit client = builder().scope("p", "e").build()) {
            getItem(client);
        }
        assertEquals(
                List.of(
                        "GET /v2/other%20project/staging/items/i HTTP/1.1",
                        "GET /v2/p/e/items/i HTTP/1.1"),
                lines());
    }

    @Test
    void sendsNoLookupForACallWithoutScope() {
        permit.api().run(Call.of(new Route("x", "GET", "/v2/{proj_id}/x"), "mine"));
        assertEquals(List.of("GET /v2/mine/x HTTP/1.1"), lines());
    }

    @Test
    void twoScopesShareConnections() {
        Permit first = permit.withScope("p1", "e1");
        Permit second = first.withScope("p2", "e2");
        getItem(first);
        getItem(second);
        first.close();
        getItem(second);
        assertEquals(
                List.of(
                        "GET /v2/p1/e1/items/i HTTP/1.1",
                        "GET /v2/p2/e2/items/i HTTP/1.1",
                        "GET /v2/p2/e2/items/i HTTP/1.1"),
                lines());
        assertEquals(1, server.connections());
    }

    @Test
    void namesTheMissingPartOfTheScope() {
        Permit project = permit.withScope("p", null);
        project.api().run(ENVIRONMENTS);
        String message =
                assertThrows(IllegalStateException.class, () -> getItem(project)).getMessage();
        assertTrue(message.startsWith("get_item needs the environment"), message);

        server.then(reply(200, "{\"organization_id\":\"o\",\"project_id\":null}"));
        message =
                assertThrows(IllegalStateException.class, () -> permit.api().run(ENVIRONMENTS))
                        .getMessage();
        assertTrue(message.startsWith("list_environments needs the project"), message);
        assertTrue(message.contains("withScope"), message);
        assertEquals(List.of("GET /v2/projects/p/envs HTTP/1.1", LOOKUP), lines());
    }

    @Test
    void ignoresAMemberOfTheScopeThatItDoesNotKnow() {
        server.then(reply(200, "{\"added\":[1]," + SCOPE.substring(1)), reply(200, "[]"));
        permit.api().run(ENVIRONMENTS);
        assertEquals(List.of(LOOKUP, "GET /v2/projects/p/envs HTTP/1.1"), lines());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", ".", "..", "a/b", "a?b", "a#b", "a%2Fb", "a\\b", "a\nb"})
    void refusesAKeyInAScope(String key) {
        assertThrows(IllegalArgumentException.class, () -> permit.withScope(key, "e"));
        if (key != null) {
            assertThrows(IllegalArgumentException.class, () -> permit.withScope("p", key));
        }
    }

    @Test
    void doesNotKeepAFailedLookup() {
        server.then(
                reply(401, "{}"),
                reply(200, "{}"),
                reply(200, "{\"organization_id\":1}"),
                reply(200, SCOPE));
        UnauthorizedException refused =
                assertThrows(UnauthorizedException.class, () -> getItem(permit));
        assertEquals("get_api_key_scope", refused.operation());
        assertThrows(UnexpectedResponseException.class, permit::getScope);
        assertThrows(UnexpectedResponseException.class, permit::getScope);
        assertEquals(new Scope("p", "e"), permit.getScope());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"project_id\":\"p\",\"environment_id\":\"e\"}",
                "{\"organization_id\":\"\",\"project_id\":\"p\",\"environment_id\":\"e\"}",
                "{\"organization_id\":\"o\",\"environment_id\":\"e\"}",
                "{\"organization_id\":\"o\",\"project_id\":null,\"environment_id\":\"e\"}",
                "{\"organization_id\":\"o\",\"project_id\":\"\",\"environment_id\":\"e\"}",
                "{\"organization_id\":\"o\",\"project_id\":\" \"}",
                "{\"organization_id\":\"o\",\"project_id\":\"p\",\"environment_id\":\"\"}",
                "{\"organization_id\":\"o\",\"project_id\":\"a/b\",\"environment_id\":\"e\"}",
            })
    void doesNotKeepAScopeThatNoCallCanUse(String scope) {
        server.then(reply(200, scope), reply(200, SCOPE));
        UnexpectedResponseException refused =
                assertThrows(UnexpectedResponseException.class, () -> getItem(permit));
        assertEquals("get_api_key_scope", refused.operation());
        assertFalse(refused.getMessage().contains("a/b"), refused.getMessage());
        getItem(permit);
        assertEquals(new Scope("p", "e"), permit.getScope());
        assertEquals(List.of(LOOKUP, LOOKUP, "GET /v2/p/e/items/i HTTP/1.1"), lines());
    }

    @Test
    void readsTheScopeOfAKeyForAnOrganizationOrAProject() {
        server.then(
                reply(200, "{\"organization_id\":\"o\",\"environment_id\":null}"),
                reply(200, "{\"organization_id\":\"o\",\"project_id\":\"p\"}"));
        assertEquals(new Scope(null, null), permit.getScope());
        try (Permit client = builder().build()) {
            assertEquals(new Scope("p", null), client.getScope());
        }
    }

    private List<CompletableFuture<Void>> callsDuringLookup(int count) throws Exception {
        List<CompletableFuture<Void>> calls = new ArrayList<>();
        calls.add(CompletableFuture.runAsync(() -> getItem(permit), command -> start(command)));
        eventually(() -> server.requests().size() == 1);
        for (int i = 1; i < count; i++) {
            calls.add(CompletableFuture.runAsync(() -> getItem(permit), command -> start(command)));
        }
        return calls;
    }

    private static void start(Runnable command) {
        Thread thread = new Thread(command);
        thread.setDaemon(true);
        thread.start();
    }

    @Test
    void concurrentCallsShareOneLookup() throws Exception {
        server.then(delayed(400, reply(200, SCOPE)));
        for (CompletableFuture<Void> call : callsDuringLookup(8)) call.join();
        assertEquals(1, lines().stream().filter(LOOKUP::equals).count());
        assertEquals(9, server.requests().size());
    }

    @Test
    void concurrentCallsShareAFailedLookup() throws Exception {
        server.then(delayed(400, reply(403, "{}")));
        for (CompletableFuture<Void> call : callsDuringLookup(4)) {
            assertEquals(ForbiddenException.class, failureOf(call).getClass());
        }
        assertEquals(List.of(LOOKUP), lines());
    }

    @Test
    void concurrentCallsShareALostConnection() throws Exception {
        server.then(delayed(400, drop()), drop());
        for (CompletableFuture<Void> call : callsDuringLookup(4)) {
            assertEquals(PermitConnectionException.class, failureOf(call).getClass());
        }
        assertEquals(2, server.requests().size());
    }

    @Test
    void concurrentCallsShareAProxyThatNeedsAPassword() throws Exception {
        try (StubServer proxy = new StubServer(delayed(400, reply(407, "")))) {
            ProxySelector selector =
                    ProxySelector.of(
                            new InetSocketAddress("127.0.0.1", URI.create(proxy.url()).getPort()));
            HttpClient http = HttpClient.newBuilder().proxy(selector).build();
            try (Permit client = builder().apiUrl("http://api.invalid").httpClient(http).build()) {
                List<CompletableFuture<Void>> calls = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    calls.add(CompletableFuture.runAsync(() -> getItem(client), PermitTest::start));
                }
                for (CompletableFuture<Void> call : calls) {
                    assertTrue(failureOf(call).getMessage().contains("a proxy asked"));
                }
            }
            assertEquals(1, proxy.requests().size());
        }
    }

    @Test
    void interruptOfTheLookupLeavesTheOthersALookup() throws Exception {
        server.then(silent(), reply(200, SCOPE));
        CompletableFuture<Void> first = new CompletableFuture<>();
        Thread thread =
                new Thread(() -> {
                    try {
                        getItem(permit);
                        first.complete(null);
                    } catch (PermitException e) {
                        first.completeExceptionally(e);
                    }
                });
        thread.start();
        eventually(() -> server.requests().size() == 1);
        CompletableFuture<Void> second =
                CompletableFuture.runAsync(() -> getItem(permit), PermitTest::start);
        Thread.sleep(200);
        thread.interrupt();
        assertTrue(failureOf(first).getMessage().contains("the thread was interrupted"));
        second.join();
        assertEquals(List.of(LOOKUP, LOOKUP, "GET /v2/p/e/items/i HTTP/1.1"), lines());
    }

    @Test
    void closeOfTheViewThatLooksUpLeavesTheOthersALookup() throws Exception {
        server.then(silent(), reply(200, SCOPE));
        Permit view = permit.withTimeout(Duration.ofSeconds(20));
        CompletableFuture<Void> first =
                CompletableFuture.runAsync(() -> getItem(view), command -> start(command));
        eventually(() -> server.requests().size() == 1);
        CompletableFuture<Void> second =
                CompletableFuture.runAsync(() -> getItem(permit), command -> start(command));
        Thread.sleep(200);
        view.close();
        assertEquals(PermitConnectionException.class, failureOf(first).getClass());
        second.join();
        assertEquals(List.of(LOOKUP, LOOKUP, "GET /v2/p/e/items/i HTTP/1.1"), lines());
    }

    /**
     * Looks up the scope with one limit, and during that with another one. A lookup waits for 10
     * seconds before it tries again.
     */
    private List<CompletableFuture<Scope>> lookups(Duration first, Duration second)
            throws Exception {
        long wait = Duration.ofSeconds(10).toNanos();
        Retries retries = new Retries(3, Duration.ofSeconds(10), longest -> wait);
        try (HttpTransport transport = HttpTransport.create(retries, new Lines(), null)) {
            ScopeSource source =
                    ScopeSource.ofKey(
                            Endpoint.api("apiUrl", server.url(), Secret.of("apiKey", KEY)));
            List<CompletableFuture<Scope>> calls = new ArrayList<>();
            calls.add(
                    CompletableFuture.supplyAsync(
                            () -> source.get(transport, first), PermitTest::start));
            eventually(() -> server.requests().size() == 1);
            calls.add(
                    CompletableFuture.supplyAsync(
                            () -> source.get(transport, second), PermitTest::start));
            eventually(() -> calls.stream().allMatch(CompletableFuture::isDone));
            return calls;
        }
    }

    private static List<Arguments> endsOfALookupThatAnotherAttemptCanFix() {
        return List.of(
                Arguments.of(RateLimitedException.class, List.of(reply(429, "{}"))),
                Arguments.of(ServerException.class, List.of(reply(503, "{}"))),
                // The JDK sends a GET again by itself.
                Arguments.of(PermitConnectionException.class, List.of(drop(), drop())));
    }

    @ParameterizedTest
    @MethodSource("endsOfALookupThatAnotherAttemptCanFix")
    void lookupWithoutTimeForARetryLeavesTheOthersALookup(
            Class<?> failure, List<StubServer.Handler> end) throws Exception {
        server.then(delayed(400, end.get(0)));
        for (StubServer.Handler more : end.subList(1, end.size())) server.then(more);
        server.then(reply(200, SCOPE));
        List<CompletableFuture<Scope>> calls =
                lookups(Duration.ofSeconds(8), Duration.ofSeconds(30));
        assertEquals(failure, failureOf(calls.get(0)).getClass());
        assertEquals(new Scope("p", "e"), calls.get(1).join());
        assertEquals(end.size() + 1, server.requests().size());
    }

    @Test
    void lookupsWithoutTimeForARetryShareTheFailure() throws Exception {
        server.then(delayed(400, reply(503, "{}")));
        for (CompletableFuture<Scope> call :
                lookups(Duration.ofSeconds(8), Duration.ofSeconds(8))) {
            assertEquals(ServerException.class, failureOf(call).getClass());
        }
        assertEquals(List.of(LOOKUP), lines());
    }

    @Test
    void waitForALookupEndsOnTimeoutOrClose() throws Exception {
        server.then(delayed(1500, reply(200, SCOPE)));
        CompletableFuture<Void> first = callsDuringLookup(1).get(0);
        Permit hurried = permit.withTimeout(Duration.ofMillis(100));
        assertThrows(PermitTimeoutException.class, () -> getItem(hurried));
        Permit view = permit.withTimeout(Duration.ofSeconds(20));
        CompletableFuture<Void> waiting =
                CompletableFuture.runAsync(() -> getItem(view), command -> start(command));
        Thread.sleep(200);
        view.close();
        assertTrue(failureOf(waiting).getMessage().contains("the client was closed"));
        assertFalse(first.isDone());
        first.join();
        assertEquals(1, lines().stream().filter(LOOKUP::equals).count());
    }

    @Test
    void lookupCountsTowardTheTimeout() {
        server.then(delayed(300, reply(200, SCOPE)), delayed(400, reply(200, "")));
        Permit hurried = permit.withTimeout(Duration.ofMillis(500));
        String message =
                assertThrows(PermitTimeoutException.class, () -> getItem(hurried)).getMessage();
        assertTrue(message.contains("within 500 ms"), message);
    }

    // Closing

    @Test
    void closedClientRefusesCallsAndViews() {
        Permit view = permit.withScope("p", "e");
        permit.close();
        permit.close();
        assertThrows(IllegalStateException.class, () -> getItem(permit));
        assertThrows(IllegalStateException.class, () -> getItem(view));
        assertThrows(IllegalStateException.class, view::getScope);
        assertThrows(IllegalStateException.class, () -> permit.withScope("p", "e"));
        assertThrows(IllegalStateException.class, () -> permit.withTimeout(Duration.ofSeconds(1)));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void closeDuringTheLookupIsALostConnectionForEveryCall() throws Exception {
        for (int round = 0; round < 10; round++) {
            Permit client = builder().build();
            server.then(silent());
            List<Thread> threads = new CopyOnWriteArrayList<>();
            List<CompletableFuture<Void>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                calls.add(
                        CompletableFuture.runAsync(
                                () -> getItem(client),
                                command -> {
                                    Thread thread = new Thread(command);
                                    threads.add(thread);
                                    thread.start();
                                }));
            }
            // Every thread waits for the lookup.
            eventually(() ->
                    threads.stream().allMatch(t -> t.getState() == Thread.State.TIMED_WAITING));
            client.close();
            for (CompletableFuture<Void> call : calls) {
                assertEquals(PermitConnectionException.class, failureOf(call).getClass());
            }
        }
    }

    @Test
    void closeBetweenTheLookupAndTheCallIsALostConnection() {
        AtomicReference<Permit> client = new AtomicReference<>();
        Lines closing =
                new Lines() {
                    @Override
                    public void log(Level level, String text) {
                        client.get().close();
                    }
                };
        server.then(reply(200, SCOPE));
        client.set(builder().logger(closing).build());
        String message =
                assertThrows(PermitConnectionException.class, () -> getItem(client.get()))
                        .getMessage();
        assertTrue(message.startsWith("get_item: the client was closed"), message);
        assertEquals(List.of(LOOKUP), lines());
    }

    @Test
    void closingAViewLeavesTheClientOpen() {
        Permit view = permit.withScope("p", "e");
        view.close();
        assertThrows(IllegalStateException.class, () -> getItem(view));
        assertThrows(IllegalStateException.class, view::getScope);
        getItem(permit.withScope("p", "e"));
        assertEquals(1, server.requests().size());
    }

    // Lists

    @Test
    void sendsThePageAndKeepsTheCounts() {
        Permit view = permit.withScope("p", "e");
        server.then(reply(200, "{\"data\":[\"a\"],\"total_count\":5,\"page_count\":3}"));
        Call search = ITEMS.withQuery(new Query().add("search", "x y"));
        Page<String> page =
                view.api()
                        .list(
                                search,
                                ListOptions.builder().page(2).perPage(2).build(),
                                JsonInput::string);
        assertEquals(List.of("a"), page.items());
        assertEquals("Page[page=2, items=1, totalCount=5]", page.toString());
        assertThrows(UnsupportedOperationException.class, () -> page.items().add("b"));
        view.api().list(search, ListOptions.DEFAULT, JsonInput::string);
        assertEquals(
                List.of(
                        "GET /v2/p/e/items?search=x%20y&page=2&per_page=2 HTTP/1.1",
                        "GET /v2/p/e/items?search=x%20y&page=1 HTTP/1.1"),
                lines());
    }

    @Test
    void readsAllPagesOverHttp() {
        server.then(reply(200, "[\"a\"]"), reply(200, "[\"b\"]"));
        Paged<String> all =
                permit.withScope("p", "e")
                        .api()
                        .all(ITEMS, Caller.MAX_PER_PAGE, ListOptions.DEFAULT, JsonInput::string);
        assertTrue(server.requests().isEmpty());
        assertEquals(List.of("a", "b"), all.stream().toList());
        assertEquals("GET /v2/p/e/items?page=3&per_page=100 HTTP/1.1", lines().get(2));
        assertEquals(3, server.requests().size());
    }

    @Test
    void scopesCompareByValue() {
        assertEquals(new Scope("p", null).hashCode(), new Scope("p", null).hashCode());
        assertNotEquals(new Scope("p", null), new Scope("p", "e"));
        assertEquals("Scope[project=p, environment=e]", new Scope("p", "e").toString());
    }
}
