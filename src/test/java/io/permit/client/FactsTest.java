package io.permit.client;

import static io.permit.client.internal.StubServer.delayed;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.permit.client.internal.Call;
import io.permit.client.internal.Query;
import io.permit.client.internal.Route;
import io.permit.client.internal.StubServer;
import io.permit.client.internal.json.JsonInput;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

@Timeout(60)
class FactsTest {
    private static final String USERS = "/v2/facts/{proj_id}/{env_id}/users";
    private static final Call CREATE =
            Call.inScope(new Route("create_user", "POST", USERS)).withBody("{}");
    private static final Call UPDATE =
            Call.inScope(new Route("update_user", "PATCH", USERS + "/{user_id}"), "a b");
    private static final Call GET =
            Call.inScope(new Route("get_user", "GET", USERS + "/{user_id}"), "a b");
    private static final Call LIST = Call.inScope(new Route("list_users", "GET", USERS));

    private StubServer api;
    private StubServer pdp;

    @BeforeEach
    void start() throws IOException {
        api = new StubServer(reply(200, "[]"));
        pdp = new StubServer(reply(200, "[]"));
    }

    @AfterEach
    void stop() throws IOException {
        api.close();
        pdp.close();
    }

    private Permit.Builder builder() {
        return Permit.builder()
                .environment(name -> null)
                .apiKey("canary-canary-canary")
                .apiUrl(api.url())
                .pdpUrl(pdp.url())
                .retry(RetryPolicy.none());
    }

    private static SyncWait seconds(long value) {
        return new SyncWait(Duration.ofSeconds(value), null);
    }

    private static String header(StubServer server, int request, String name) {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(server.requests().get(request).headers());
        return headers.get(name);
    }

    private static List<String> lines(StubServer server) {
        return server.requests().stream().map(StubServer.Request::line).toList();
    }

    @Test
    void goToTheApiByDefault() {
        try (Permit permit = builder().scope("p", "e").build()) {
            permit.facts().run(GET);
            assertThrows(IllegalStateException.class, () -> permit.facts().waitForSync(seconds(1)));
        }
        assertEquals(List.of("GET /v2/facts/p/e/users/a%20b HTTP/1.1"), lines(api));
        assertTrue(pdp.requests().isEmpty());
    }

    @Test
    void goThroughThePdpWithoutAScope() {
        try (Permit permit = builder().factsViaPdp(true).build()) {
            permit.facts().run(GET);
            permit.facts().run(CREATE);
            permit.withTimeout(Duration.ofSeconds(9)).facts().run(GET);
            Call search = LIST.withQuery(new Query().add("search", "x"));
            permit.facts().list(search, ListOptions.DEFAULT, JsonInput::string);
            permit.facts()
                    .all(LIST, 100, ListOptions.DEFAULT, JsonInput::string)
                    .forEach(item -> {});
        }
        assertEquals(
                List.of(
                        "GET /facts/users/a%20b HTTP/1.1",
                        "POST /facts/users HTTP/1.1",
                        "GET /facts/users/a%20b HTTP/1.1",
                        "GET /facts/users?search=x&page=1 HTTP/1.1",
                        "GET /facts/users?page=1&per_page=100 HTTP/1.1"),
                lines(pdp));
        assertEquals("{}", pdp.requests().get(1).body());
        assertEquals("Bearer canary-canary-canary", header(pdp, 0, "Authorization"));
        assertNull(header(pdp, 1, "X-Wait-Timeout"));
        assertTrue(api.requests().isEmpty());
    }

    @Test
    void refuseAnotherScopeThroughThePdp() {
        try (Permit permit = builder().scope("p", "e").factsViaPdp(true).build()) {
            Permit other = permit.withScope("p", "other");
            List<Facts> copies =
                    List.of(
                            other.facts(),
                            other.facts().waitForSync(seconds(1)),
                            other.withTimeout(Duration.ofSeconds(9)).facts());
            for (Facts facts : copies) {
                String message =
                        assertThrows(IllegalStateException.class, () -> facts.run(CREATE))
                                .getMessage();
                assertTrue(message.startsWith("create_user "), message);
                assertTrue(message.contains("without factsViaPdp"), message);
            }
            assertThrows(
                    IllegalStateException.class, () -> other.facts().call(GET, JsonInput::string));
            assertThrows(
                    IllegalStateException.class,
                    () -> other.facts().list(LIST, ListOptions.DEFAULT, JsonInput::string));
            assertThrows(
                    IllegalStateException.class,
                    () -> other.facts().all(LIST, 100, ListOptions.DEFAULT, JsonInput::string));
            assertTrue(pdp.requests().isEmpty());

            other.api().run(GET);
            permit.facts().run(GET);
        }
        assertEquals(List.of("GET /v2/facts/p/other/users/a%20b HTTP/1.1"), lines(api));
        assertEquals(List.of("GET /facts/users/a%20b HTTP/1.1"), lines(pdp));
    }

    @Test
    void goToTheApiInAnotherScope() {
        try (Permit permit = builder().build()) {
            permit.withScope("p", "other").facts().run(GET);
        }
        assertEquals(List.of("GET /v2/facts/p/other/users/a%20b HTTP/1.1"), lines(api));
    }

    @Test
    void waitOfTheClientIsOnlyOnWritesThatWait() {
        Duration wait = Duration.ofMillis(1500);
        try (Permit permit =
                builder().factsViaPdp(true).waitForSync(wait, SyncPolicy.FAIL).build()) {
            permit.withTimeout(Duration.ofSeconds(9)).facts().run(CREATE);
            permit.facts().run(GET);
            permit.facts().waitForSync(seconds(0)).run(UPDATE);
        }
        assertEquals("1.5", header(pdp, 0, "X-Wait-Timeout"));
        assertEquals("fail", header(pdp, 0, "X-Timeout-Policy"));
        assertNull(header(pdp, 1, "X-Wait-Timeout"));
        assertNull(header(pdp, 1, "X-Timeout-Policy"));
        assertEquals("0", header(pdp, 2, "X-Wait-Timeout"));
        assertEquals("fail", header(pdp, 2, "X-Timeout-Policy"));
    }

    @Test
    void waitOfACopyRefusesOtherCallsAndLeavesTheOriginalAlone() {
        try (Permit permit = builder().factsViaPdp(true).build()) {
            Facts waiting =
                    permit.facts()
                            .waitForSync(new SyncWait(Duration.ofSeconds(10), SyncPolicy.IGNORE));
            String message =
                    assertThrows(IllegalStateException.class, () -> waiting.run(GET)).getMessage();
            assertTrue(message.contains("get_user"), message);
            assertThrows(
                    IllegalStateException.class,
                    () -> waiting.all(LIST, 100, ListOptions.DEFAULT, JsonInput::string));
            assertTrue(pdp.requests().isEmpty());
            waiting.run(CREATE);
            permit.facts().run(CREATE);
        }
        assertEquals("10", header(pdp, 0, "X-Wait-Timeout"));
        assertEquals("ignore", header(pdp, 0, "X-Timeout-Policy"));
        assertNull(header(pdp, 1, "X-Wait-Timeout"));
    }

    @ParameterizedTest
    @CsvSource({"PT0S, 0", "PT0.5S, 0.5", "PT0.000000001S, 0.000000001", "PT100S, 100"})
    void writesTheWaitInSeconds(Duration wait, String header) {
        assertEquals(Map.of("X-Wait-Timeout", header), new SyncWait(wait, null).headers());
    }

    @Test
    void waitExtendsTheDeadlineAndTheTimeoutIsThatOfTheApi() {
        Permit.Builder builder =
                builder()
                        .factsViaPdp(true)
                        .apiTimeout(Duration.ofMillis(200))
                        .pdpTimeout(Duration.ofSeconds(20));
        try (Permit permit = builder.build()) {
            Facts waiting = permit.facts().waitForSync(new SyncWait(Duration.ofSeconds(5), null));
            pdp.then(delayed(600, reply(200, "")), delayed(600, reply(200, "")));
            waiting.run(CREATE);
            assertThrows(PermitTimeoutException.class, () -> permit.facts().run(CREATE));
        }
        Duration forever = Duration.ofSeconds(Long.MAX_VALUE);
        try (Permit permit =
                builder().factsViaPdp(true).timeout(forever).waitForSync(forever).build()) {
            permit.facts().run(CREATE);
        }
    }

    /** The clients for the API and the PDP do not share connections, even to the same server. */
    @Test
    void sendsFactsOverTheConnectionsForThePdp() {
        Permit.Builder builder = builder().apiUrl(pdp.url()).scope("p", "e").factsViaPdp(true);
        try (Permit permit = builder.build()) {
            permit.pdp().run(Call.of(new Route("x", "GET", "/x")));
            permit.facts().run(CREATE);
            permit.withTimeout(Duration.ofSeconds(9)).facts().run(CREATE);
            assertEquals(1, pdp.connections());
            permit.api().run(GET);
            assertEquals(2, pdp.connections());
        }
    }

    @Test
    void errorsTellWhatThePdpMeans() {
        try (Permit permit = builder().factsViaPdp(true).build()) {
            pdp.then(reply(404, ""), reply(404, "{\"detail\":\"no user\"}"), reply(424, "{}"));
            assertTrue(message(permit).contains("Only the PDP container serves this call"));
            assertFalse(message(permit).contains("container"));
            assertTrue(message(permit).contains("Permit made the change"));
        }
    }

    private static String message(Permit permit) {
        return assertThrows(PermitApiException.class, () -> permit.facts().run(UPDATE))
                .getMessage();
    }

    @Test
    void refusesAKeyThroughThePdp() {
        Call call = Call.inScope(new Route("get_user", "GET", USERS + "/{user_id}"), "a?b");
        try (Permit permit = builder().factsViaPdp(true).build()) {
            assertThrows(IllegalArgumentException.class, () -> permit.facts().run(call));
        }
        assertTrue(pdp.requests().isEmpty());
    }

    @Test
    void refusesARouteThatIsNotOfTheFactsApi() {
        Call call = Call.inScope(new Route("x", "GET", "/v2/schema/{proj_id}/{env_id}/roles"));
        try (Permit permit = builder().factsViaPdp(true).build()) {
            assertThrows(IllegalStateException.class, () -> permit.facts().run(call));
        }
    }

    @Test
    void refusesAWaitThatNothingCanDo() {
        Permit.Builder builder = builder();
        assertThrows(
                IllegalArgumentException.class, () -> builder.waitForSync(Duration.ofNanos(-1)));
        builder.waitForSync(Duration.ofSeconds(1));
        assertThrows(IllegalArgumentException.class, builder::build);
    }

    @ParameterizedTest
    @CsvSource({
        "https://cloudpdp.api.permit.io, true, 1",
        "https://CloudPDP.api.permit.io, true, 1",
        "https://CloudPDP.api.permit.io.:443/, true, 1",
        "https://cloudpdp.api.permit.io, false, 0",
        "https://pdp.example.com, true, 0"
    })
    void warnsAboutTheCloudPdp(String url, boolean factsViaPdp, int warnings) {
        PermitTest.Lines log = new PermitTest.Lines();
        builder().pdpUrl(url).factsViaPdp(factsViaPdp).logger(log).build().close();
        assertEquals(warnings, log.lines().size());
        for (String line : log.lines()) {
            assertTrue(line.startsWith("WARNING Facts go through the PDP"), line);
        }
    }

    /** The PDP documents a route of its own for each write that waits. */
    @Test
    void waitsForTheWritesThatTheSpecOfThePdpHas() throws IOException {
        JsonObject registry =
                JsonParser.parseString(Files.readString(Path.of("api-specs/specs/operations.json")))
                        .getAsJsonObject();
        TreeSet<String> documented = new TreeSet<>();
        for (JsonElement row : registry.getAsJsonArray("pdp")) {
            String route = row.getAsJsonObject().get("route").getAsString();
            if (!route.contains(" /facts/") || route.startsWith("ANY ")) continue;
            String[] parts = route.split(" /facts/");
            documented.add(parts[0] + " /v2/facts/{proj_id}/{env_id}/" + parts[1]);
        }
        TreeSet<String> waiting = new TreeSet<>();
        for (JsonElement row : registry.getAsJsonArray("api")) {
            JsonObject operation = row.getAsJsonObject();
            if (Facts.WAITING.contains(operation.get("id").getAsString())) {
                waiting.add(operation.get("route").getAsString());
            }
        }
        assertEquals(11, documented.size());
        assertEquals(documented, waiting);
    }
}
