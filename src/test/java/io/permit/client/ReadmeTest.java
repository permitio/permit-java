package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpsServer;

import io.permit.client.internal.Program;
import io.permit.client.internal.StubServer;
import io.permit.client.internal.TestTls;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;
import io.permit.client.model.UserRoleCreate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The code of README.md, and the behaviour that it describes. */
@Timeout(60)
class ReadmeTest {
    private static final Path SOURCE = Path.of("src/test/java/io/permit/client/ReadmeTest.java");
    private static final Path PROGRAM = Path.of("src/test/java/example/DocumentAccess.java");
    private static final Pattern EXAMPLE = Pattern.compile("```java\\n(.*?)```", Pattern.DOTALL);

    private static final String USER =
            """
            {"key": "alice", "id": "1", "organization_id": "o", "project_id": "p",
             "environment_id": "e", "created_at": "2026-01-01T00:00:00Z",
             "updated_at": "2026-01-01T00:00:00Z"}
            """;

    private static final String ASSIGNMENT =
            """
            {"id": "1", "user": "alice", "role": "viewer", "tenant": "engineering",
             "user_id": "1", "role_id": "2", "tenant_id": "3", "organization_id": "o",
             "project_id": "p", "environment_id": "e", "created_at": "2026-01-01T00:00:00Z"}
            """;

    private final System.Logger logger = System.getLogger(ReadmeTest.class.getName());
    private final String apiKey = "canary-canary-canary";
    private StubServer server;
    private String pdpUrl;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        pdpUrl = server.url();
        permit =
                Permit.builder()
                        .apiKey(apiKey)
                        .apiUrl(server.url())
                        .pdpUrl(pdpUrl)
                        .scope("p", "e")
                        .retry(RetryPolicy.none())
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private static String withoutSpaces(String text) {
        return text.replaceAll("\\s", "");
    }

    private String line(int request) {
        return server.requests().get(request).line();
    }

    @Test
    void theReadmeShowsOnlyCodeThatRunsHere() throws IOException {
        String source = withoutSpaces(Files.readString(SOURCE) + Files.readString(PROGRAM));
        Matcher example = EXAMPLE.matcher(Files.readString(Path.of("README.md")));
        int checked = 0;
        while (example.find()) {
            assertTrue(source.contains(withoutSpaces(example.group(1))), example.group(1));
            checked++;
        }
        assertTrue(checked > 0, "The README has no example");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theProgramPrintsTheDecision(boolean allow) throws Exception {
        server.then(reply(200, "{\"allow\":" + allow + "}"));
        String output =
                Program.run(
                        "example.DocumentAccess",
                        Map.of("PERMIT_API_KEY", apiKey, "PERMIT_PDP_URL", pdpUrl));
        assertEquals(allow ? "Allowed" : "Denied", output);
        assertEquals("POST /allowed HTTP/1.1", line(0));
    }

    @Test
    void theJvmSettingsNameTheProxyAndTheEnvironmentDoesNot() throws Exception {
        server.then(reply(200, "{\"allow\":true}"));
        String unused = "http://127.0.0.1:1";
        String port = pdpUrl.substring(pdpUrl.lastIndexOf(':') + 1);
        Map<String, String> environment =
                Map.of(
                        "PERMIT_API_KEY", apiKey,
                        "PERMIT_PDP_URL", "http://pdp.example.com:7766",
                        "HTTP_PROXY", unused,
                        "HTTPS_PROXY", unused,
                        "NO_PROXY", "pdp.example.com");
        String output =
                Program.run(
                        "example.DocumentAccess",
                        environment,
                        "-Dhttp.proxyHost=127.0.0.1",
                        "-Dhttp.proxyPort=" + port);
        assertEquals("Allowed", output);
        assertEquals("POST http://pdp.example.com:7766/allowed HTTP/1.1", line(0));
    }

    @Test
    void anHttpClientOfTheApplicationAddsAHeader() throws Exception {
        server.then(reply(200, "{\"allow\":true}"));
        String output =
                Program.run(
                        "example.OwnHeadersExample",
                        Map.of("PERMIT_API_KEY", apiKey, "PERMIT_PDP_URL", pdpUrl));
        assertEquals("Allowed", output);
        Map<String, String> headers = server.requests().get(0).headers();
        assertEquals("orders", headers.get("x-gateway-team"));
        assertEquals("Bearer " + apiKey, headers.get("authorization"));
    }

    @Test
    void trustsAPrivateCertificate(@TempDir Path directory) throws Exception {
        Path keys = directory.resolve("keys.p12");
        HttpsServer https = TestTls.server(TestTls.selfSigned(keys));
        try {
            https.removeContext("/");
            https.createContext(
                    "/allowed",
                    exchange -> {
                        byte[] allow = "{\"allow\":true}".getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(200, allow.length);
                        exchange.getResponseBody().write(allow);
                        exchange.close();
                    });
            byte[] certificate =
                    KeyStore.getInstance(keys.toFile(), "changeit".toCharArray())
                            .getCertificate("mykey")
                            .getEncoded();
            Path pem = directory.resolve("company-ca.pem");
            Files.writeString(
                    pem,
                    "-----BEGIN CERTIFICATE-----\n"
                            + Base64.getMimeEncoder().encodeToString(certificate)
                            + "\n-----END CERTIFICATE-----\n");
            String output =
                    Program.run(
                            "example.PrivateCertificateExample",
                            Map.of(
                                    "PERMIT_API_KEY",
                                    apiKey,
                                    "PERMIT_PDP_URL",
                                    "https://localhost:" + https.getAddress().getPort(),
                                    "COMPANY_CA",
                                    pem.toString()));
            assertEquals("Allowed", output);
        } finally {
            https.stop(0);
        }
    }

    boolean mayRead(User user, Resource document) {
        try {
            return permit.check(user, "read", document);
        } catch (PermitException e) {
            logger.log(System.Logger.Level.ERROR, "Access denied, because the check failed", e);
            return false;
        }
    }

    @Test
    void deniesWhenACheckFails() {
        server.then(reply(200, "{\"allow\":true}"), reply(503, "{}"), reply(200, "{}"));
        User alice = User.of("alice");
        Resource document = Resource.of("document");
        assertTrue(mayRead(alice, document));
        assertFalse(mayRead(alice, document));
        assertFalse(mayRead(alice, document));
        assertThrows(IllegalArgumentException.class, () -> User.of(""));
    }

    /** A pool of threads and, from Java 21, a virtual thread for each call. */
    static List<ExecutorService> executors() throws ReflectiveOperationException {
        ExecutorService executor = Executors.newFixedThreadPool(20);
        if (Runtime.version().feature() < 21) return List.of(executor);
        // The tests compile for Java 17.
        Object virtual = Executors.class.getMethod("newVirtualThreadPerTaskExecutor").invoke(null);
        return List.of(executor, (ExecutorService) virtual);
    }

    @ParameterizedTest
    @MethodSource("executors")
    void checksOnAnExecutor(ExecutorService executor) throws Exception {
        StubServer.Handler allow = reply(200, "{\"allow\":true}");
        server.then(Collections.nCopies(100, allow).toArray(new StubServer.Handler[0]));
        User alice = User.of("alice");
        Resource report = Resource.of("document", "report-7");
        List<Future<Boolean>> decisions = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            Future<Boolean> allowed = executor.submit(() -> mayRead(alice, report));
            decisions.add(allowed);
        }
        for (Future<Boolean> decision : decisions) assertTrue(decision.get());
        executor.shutdown();
    }

    @ParameterizedTest
    @MethodSource("executors")
    void cancelInterruptsTheCall(ExecutorService executor) throws Exception {
        server.then(StubServer.silent());
        CompletableFuture<PermitException> failure = new CompletableFuture<>();
        CompletableFuture<Boolean> interrupted = new CompletableFuture<>();
        Future<?> allowed =
                executor.submit(() -> {
                    try {
                        permit.check(User.of("alice"), "read", Resource.of("document"));
                    } catch (PermitException e) {
                        interrupted.complete(Thread.currentThread().isInterrupted());
                        failure.complete(e);
                    }
                });
        while (server.requests().isEmpty()) Thread.sleep(10);
        allowed.cancel(true);
        assertInstanceOf(PermitConnectionException.class, failure.get(5, TimeUnit.SECONDS));
        assertTrue(interrupted.get());
        while (server.openConnections() > 0) Thread.sleep(10);
        executor.shutdown();
    }

    @Test
    void checksOneObjectWithAttributes() {
        server.then(reply(200, "{\"allow\":true}"));
        User alice = User.of("alice").withAttribute("department", "engineering");
        Resource report = Resource.of("document", "report-7").inTenant("engineering");
        boolean allowed = permit.check(alice, "read", report);
        assertTrue(allowed);
        Map<String, Object> body = Bodies.object(server.requests().get(0).body());
        assertEquals(
                Map.of("key", "alice", "attributes", Map.of("department", "engineering")),
                body.get("user"));
    }

    @Test
    void filtersObjects() {
        server.then(reply(200, "{\"allow\":[{\"allow\":false},{\"allow\":true}]}"));
        User alice = User.of("alice");
        List<String> reports = List.of("report-7", "report-8");
        List<String> readable =
                permit.filterObjects(
                        alice,
                        "read",
                        reports,
                        key -> Resource.of("document", key).inTenant("engineering"));
        assertEquals(List.of("report-8"), readable);
        assertEquals(1, server.requests().size());
    }

    @Test
    void savesAUserAndARole() {
        server.then(reply(201, USER), reply(201, ASSIGNMENT));
        permit.users().sync(UserCreate.builder("alice").email("alice@example.com").build());
        permit.users()
                .assignRole(
                        "alice", UserRoleCreate.builder("viewer").tenant("engineering").build());
        assertEquals("PUT /v2/facts/p/e/users/alice HTTP/1.1", line(0));
        assertEquals("POST /v2/facts/p/e/users/alice/roles HTTP/1.1", line(1));
    }

    @Test
    void readsEveryUser() {
        server.then(reply(200, "[" + USER + "]"));
        List<String> keys = new ArrayList<>();
        for (UserRead user : permit.users().all()) {
            keys.add(user.key());
        }
        assertEquals(List.of("alice"), keys);
    }

    @Test
    void writesFactsThroughThePdp() {
        server.then(reply(201, USER), reply(200, "{\"allow\":true}"));
        Permit permit =
                Permit.builder()
                        .apiKey(apiKey)
                        .pdpUrl(pdpUrl)
                        .factsViaPdp(true)
                        .waitForSync(Duration.ofSeconds(5), SyncPolicy.FAIL)
                        .build();
        permit.users().sync(UserCreate.builder("alice").build());
        boolean allowed = permit.check(User.of("alice"), "read", Resource.of("document"));
        assertTrue(allowed);
        assertEquals("PUT /facts/users/alice HTTP/1.1", line(0));
        Permit other = permit.withScope("p", "e");
        assertThrows(IllegalStateException.class, () -> other.users().get("alice"));
        assertEquals(2, server.requests().size());
        permit.close();
    }

    @Test
    void actsOnAnotherEnvironment() {
        server.then(reply(200, USER), reply(200, "{\"allow\":true}"));
        Permit staging = permit.withScope("my-project", "staging");
        UserRead alice = staging.users().get("alice");
        assertEquals("alice", alice.key());
        staging.check(User.of("alice"), "read", Resource.of("document"));
        assertEquals("GET /v2/facts/my-project/staging/users/alice HTTP/1.1", line(0));
        assertEquals("POST /allowed HTTP/1.1", line(1));
    }
}
