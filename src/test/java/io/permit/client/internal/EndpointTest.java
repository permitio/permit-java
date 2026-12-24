package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

class EndpointTest {
    private static final String KEY = "permit_key_canary";
    private static final Secret SECRET = Secret.of("apiKey", KEY);
    private static final Route ROLES =
            new Route("list_roles", "GET", "/v2/facts/users/{user_id}/roles");
    private static final String LONG_KEY = "k".repeat(8_000);

    private static Endpoint api(String url) {
        return Endpoint.api("apiUrl", url, SECRET);
    }

    private static Endpoint pdp(String url) {
        return Endpoint.pdp("pdpUrl", url, SECRET);
    }

    /** Key, encoded segment, whether the client also sends it through the PDP. */
    static Stream<Arguments> sendableKeys() {
        return Stream.of(
                Arguments.of("alice@acme.com", "alice%40acme.com", true),
                Arguments.of("a b", "a%20b", true),
                Arguments.of("a+b", "a%2Bb", true),
                Arguments.of("a;b", "a%3Bb", true),
                Arguments.of("a:b|c&d=e", "a%3Ab%7Cc%26d%3De", true),
                Arguments.of("...", "...", true),
                Arguments.of(".a", ".a", true),
                Arguments.of("a..b", "a..b", true),
                Arguments.of("100%", "100%25", true),
                Arguments.of("\u00e9t\u00e9", "%C3%A9t%C3%A9", true),
                Arguments.of("\u5bc6", "%E5%AF%86", true),
                Arguments.of("\ud83d\ude00", "%F0%9F%98%80", true),
                Arguments.of("{user_id}", "%7Buser_id%7D", true),
                Arguments.of(LONG_KEY, LONG_KEY, true),
                Arguments.of("a?b", "a%3Fb", false),
                Arguments.of("a#b", "a%23b", false),
                Arguments.of("a\\b", "a%5Cb", false),
                Arguments.of("a\\..b", "a%5C..b", false),
                Arguments.of("a\\...", "a%5C...", false),
                Arguments.of("\\", "%5C", false),
                Arguments.of("a%2Fb", "a%252Fb", false),
                Arguments.of("%2e%2e", "%252e%252e", false),
                Arguments.of("a;", "a%3B", false),
                Arguments.of("a\nb", "a%0Ab", false),
                Arguments.of("a\u0000b", "a%00b", false),
                Arguments.of("a\u0085b", "a%C2%85b", false));
    }

    @ParameterizedTest
    @MethodSource("sendableKeys")
    void encodesAKeyAsOneSegment(String key, String segment, boolean throughPdp) {
        String path = "/v2/facts/users/" + segment + "/roles";
        URI uri = api("https://api.permit.io").request(ROLES, new Query(), key).build().uri();
        assertEquals("https://api.permit.io" + path, uri.toString());

        Endpoint pdp = pdp("http://localhost:7766");
        if (throughPdp) {
            uri = pdp.request(ROLES, new Query(), key).build().uri();
            assertEquals("http://localhost:7766" + path, uri.toString());
        } else {
            assertRefused(pdp, key);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                " ",
                "\t",
                ".",
                "..",
                "..\\a",
                ".\\a",
                "a\\..",
                "a\\.",
                "a\\..\\b",
                "/",
                "a/b",
                "../tenants/t",
                "bob/roles",
                "\ud83d",
                "a\udc00"
            })
    void refusesAKeyForTheApiAndThroughThePdp(String key) {
        assertRefused(api("https://api.permit.io"), key);
        assertRefused(pdp("http://localhost:7766"), key);
    }

    private static void assertRefused(Endpoint endpoint, String key) {
        String message =
                assertThrows(
                                IllegalArgumentException.class,
                                () -> endpoint.request(ROLES, new Query(), key))
                        .getMessage();
        assertTrue(message.startsWith("list_roles: user_id "), message);
        if (key != null && key.length() > 3) assertFalse(message.contains(key), message);
    }

    @ParameterizedTest
    @MethodSource("sendableKeys")
    void serverReadsTheSameKeyBack(String key, String segment, boolean throughPdp)
            throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    path.set(exchange.getRequestURI().getRawPath());
                    query.set(exchange.getRequestURI().getRawQuery());
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                });
        server.start();
        try {
            Endpoint endpoint = api("http://localhost:" + server.getAddress().getPort() + "/base/");
            HttpRequest request =
                    endpoint.request(ROLES, new Query().add("search", key), key).GET().build();
            send(request);
        } finally {
            server.stop(0);
        }
        String[] segments = path.get().split("/", -1);
        assertEquals(7, segments.length, path.get());
        assertEquals(key, URLDecoder.decode(segments[5], StandardCharsets.UTF_8));
        assertEquals("roles", segments[6]);
        assertEquals("search=" + segment, query.get());
    }

    private static void send(HttpRequest request) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        assertEquals(
                204, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.permit.io, https://api.permit.io/v2/x",
        "https://api.permit.io/, https://api.permit.io/v2/x",
        "https://proxy.acme.com/permit, https://proxy.acme.com/permit/v2/x",
        "https://proxy.acme.com/permit//, https://proxy.acme.com/permit/v2/x",
        "https://proxy.acme.com/a%20b/, https://proxy.acme.com/a%20b/v2/x",
        "HTTP://localhost:7766, HTTP://localhost:7766/v2/x",
        "http://[::1]:7766/, http://[::1]:7766/v2/x"
    })
    void joinsTheBaseUrlAndThePath(String base, String expected) {
        Route route = new Route("x", "GET", "/v2/x");
        assertEquals(expected, api(base).request(route, new Query()).build().uri().toString());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "api.permit.io",
                "ftp://api.permit.io",
                "https://",
                "http://",
                "http:///",
                "http://?",
                "http://#",
                "http://:7766",
                "http:api.permit.io",
                "http:/api.permit.io",
                "http:\\\\api.permit.io",
                "http://api.permit.io\\@evil.example",
                "//api.permit.io",
                "file:///etc/hosts",
                "https://api.permit.io?",
                "https://api.permit.io#",
                "https:///v2",
                "https://user:hunter2@api.permit.io",
                "https://hunter2@my_pdp",
                "http://my_pdp:7766",
                "http://localhost:0",
                "http://localhost:70000",
                "https://api.permit.io?token=hunter2",
                "https://api.permit.io#hunter2",
                "https://api.permit.io/a/../hunter2",
                "https://api.permit.io/a//hunter2",
                "https://api.permit.io/hunter2 ",
                "https://api.permit.io\n"
            })
    void refusesAnUnusableBaseUrlWithoutQuotingIt(String url) {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> api(url));
        assertTrue(error.getMessage().startsWith("apiUrl "), error.getMessage());
        assertFalse(error.toString().contains("hunter2"), error.toString());
        assertEquals(null, error.getCause());
    }

    @Test
    void saysWhatToDoAboutAnUnderscoreInTheHost() {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> api("http://my_pdp:7766"));
        assertTrue(
                error.getMessage().contains("a service name or network alias without one"),
                error.getMessage());
    }

    @Test
    void sendsTheApiKeyInOneHeaderToTheConfiguredHost() {
        HttpRequest request =
                pdp("http://pdp:7766").request(new Route("x", "GET", "/v2/x"), new Query()).build();
        assertEquals(List.of("Bearer " + KEY), request.headers().allValues("Authorization"));
        assertEquals("pdp", request.uri().getHost());
        assertFalse(request.toString().contains(KEY));
    }

    @Test
    void encodesQueryValuesInOrder() {
        Query query =
                new Query()
                        .add("search", "a&b=c d+e#%2F")
                        .add("unset", null)
                        .add("empty", "")
                        .addAll("role", List.of("x", "y"));
        assertEquals("search=a%26b%3Dc%20d%2Be%23%252F&empty=&role=x&role=y", query.encoded());
        assertThrows(IllegalArgumentException.class, () -> new Query().add("search", "\ud83d"));
    }

    @Test
    void checksTheTemplateAndTheNumberOfKeys() {
        Endpoint api = api("https://api.permit.io");
        assertAll(
                () ->
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> new Route("x", "GET", "v2/x")),
                () ->
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> new Route("x", "GET", "/v2/")),
                () ->
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> new Route("x", "GET", "/a{b}")),
                () ->
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> api.request(ROLES, new Query())),
                () ->
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> api.request(ROLES, new Query(), "a", "b")));
    }

    @Test
    void knowsLoopbackHosts() {
        assertTrue(pdp("http://localhost:7766").isLoopback());
        assertTrue(pdp("http://127.0.0.1:7766").isLoopback());
        assertTrue(pdp("http://[::1]:7766").isLoopback());
        assertFalse(pdp("http://pdp:7766").isLoopback());
        assertFalse(pdp("http://127.0.0.1.example.com").isLoopback());
        assertFalse(pdp("https://pdp:7766").sendsKeyInClear());
    }
}
