package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

class CompareLiveSpecsTest {
    private static final String PINNED_DIGEST = "sha256:" + "a".repeat(64);
    private static final String NEW_DIGEST = "sha256:" + "b".repeat(64);
    private static final String SPEC =
            """
            {"openapi": "3.1.0",
             "info": {"title": "API", "version": "1"},
             "paths": {
              "/users": {"get": {"operationId": "list_users"},
                         "post": {"operationId": "create_user"}},
              "/roles": {"get": {"operationId": "list_roles"}}},
             "components": {"schemas": {
              "User": {"type": "object", "example": {"id": "1"}},
              "Role": {"type": "object"}}}}
            """;

    @TempDir Path directory;

    private final Map<String, String> replies = new HashMap<>();
    private HttpServer server;

    @BeforeEach
    void pinTheSpecsAndServeTheSame() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    String reply = replies.get(exchange.getRequestURI().getPath());
                    byte[] body = (reply == null ? "" : reply).getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(
                            reply == null ? 503 : 200, body.length == 0 ? -1 : body.length);
                    if (body.length > 0) exchange.getResponseBody().write(body);
                    exchange.close();
                });
        server.start();
        String pinned = SpecNormalizer.normalize(Json.parse(SPEC));
        JsonObject sources = new JsonObject();
        for (String name : PinnedSpecs.NAMES) {
            Files.writeString(PinnedSpecs.file(directory, name), pinned);
            JsonObject source = new JsonObject();
            if (name.equals(PinnedSpecs.PDP_CONTAINER)) {
                source.addProperty("image", "permitio/pdp-v2:1.0.0@" + PINNED_DIGEST);
            } else {
                source.addProperty("url", url("/" + name).toString());
            }
            source.addProperty("sha256", Json.sha256(pinned));
            sources.add(name, source);
            replies.put("/" + name, SPEC);
        }
        Files.writeString(PinnedSpecs.sources(directory), Json.write(sources));
        serveLatest(PINNED_DIGEST);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private URI url(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    private void serveLatest(String digest) {
        replies.put(
                "/tags",
                """
                {"results": [{"name": "latest", "digest": "%s"},
                             {"name": "1.1.0", "digest": "%s"},
                             {"name": "1.0.0", "digest": "%s"}]}
                """
                        .formatted(digest, NEW_DIGEST, PINNED_DIGEST));
    }

    private List<CompareLiveSpecs.Result> compare() throws IOException, InterruptedException {
        return CompareLiveSpecs.compare(directory, url("/tags"));
    }

    private CompareLiveSpecs.Result compare(String name) throws IOException, InterruptedException {
        return compare().stream().filter(result -> result.spec().equals(name)).findFirst().get();
    }

    @Test
    void sameSpecsHaveNoDifference() throws Exception {
        // Only an example differs, which each server of the API invents anew.
        replies.put("/control-plane", SPEC.replace("\"id\": \"1\"", "\"id\": \"2\""));
        for (CompareLiveSpecs.Result result : compare()) {
            assertEquals(CompareLiveSpecs.State.SAME, result.state(), result.toString());
        }
    }

    @Test
    void namesWhatChangedInASpec() throws Exception {
        replies.put(
                "/control-plane",
                SPEC.replace("\"/roles\"", "\"/groups\"")
                        .replace("create_user", "add_user")
                        .replace(
                                "\"Role\": {\"type\": \"object\"}",
                                "\"Role\": {\"type\": \"string\"}"));
        var result = compare(PinnedSpecs.CONTROL_PLANE);
        assertEquals(CompareLiveSpecs.State.CHANGED, result.state());
        assertEquals(
                "1 operation added, 1 operation removed, 1 operation changed, 1 schema changed",
                result.summary());
        assertEquals(
                List.of(
                        "operation added: GET /groups",
                        "operation removed: GET /roles",
                        "operation changed: POST /users",
                        "schema changed: Role"),
                result.details());
        assertEquals(CompareLiveSpecs.State.SAME, compare(PinnedSpecs.PDP_CLOUD).state());
    }

    @Test
    void findsAChangeOutsideOperationsAndSchemas() throws Exception {
        replies.put("/pdp-cloud", SPEC.replace("\"version\": \"1\"", "\"version\": \"2\""));
        var result = compare(PinnedSpecs.PDP_CLOUD);
        assertEquals(CompareLiveSpecs.State.CHANGED, result.state());
        assertEquals("other parts changed", result.summary());
    }

    @Test
    void namesTheNewestPdpImage() throws Exception {
        serveLatest(NEW_DIGEST);
        var result = compare(PinnedSpecs.PDP_CONTAINER);
        assertEquals(CompareLiveSpecs.State.CHANGED, result.state());
        assertEquals("pinned 1.0.0, and latest is 1.1.0", result.summary());
        assertEquals(List.of("latest: permitio/pdp-v2@" + NEW_DIGEST), result.details());
    }

    @Test
    void oneSpecThatCannotBeReadLeavesTheOthersCompared() throws Exception {
        replies.put("/control-plane", SPEC.replace("list_roles", "all_roles"));
        for (String broken : new String[] {null, "{}", "not JSON", "[]"}) {
            replies.put("/pdp-cloud", broken);
            replies.put("/tags", broken);
            assertEquals(
                    CompareLiveSpecs.State.CHANGED, compare(PinnedSpecs.CONTROL_PLANE).state());
            assertEquals(CompareLiveSpecs.State.UNKNOWN, compare(PinnedSpecs.PDP_CLOUD).state());
            assertEquals(
                    CompareLiveSpecs.State.UNKNOWN, compare(PinnedSpecs.PDP_CONTAINER).state());
        }
    }

    @Test
    void refusesADigestOfAnotherForm() throws Exception {
        serveLatest("latest");
        assertEquals(CompareLiveSpecs.State.UNKNOWN, compare(PinnedSpecs.PDP_CONTAINER).state());
    }

    @Test
    void changesNoPinnedFile() throws Exception {
        Map<Path, String> before = files();
        replies.put("/control-plane", SPEC.replace("/roles", "/groups"));
        serveLatest(NEW_DIGEST);
        compare();
        assertEquals(before, files());
    }

    private Map<Path, String> files() throws IOException {
        Map<Path, String> files = new HashMap<>();
        try (Stream<Path> paths = Files.list(directory)) {
            for (Path path : paths.toList()) files.put(path, Files.readString(path));
        }
        return files;
    }

    @Test
    void theReportForTheMessageSaysWhatIsKnown() throws Exception {
        assertEquals(
                "report={\"result\":\"passed\",\"reason\":\"\",\"lines\":[]}\n",
                CompareLiveSpecs.output(compare()));
        replies.remove("/pdp-cloud");
        JsonObject incomplete = report();
        // Nothing changed so far, but that is not the same as "passed".
        assertEquals("unknown", Json.text(incomplete, "result"));
        assertTrue(Json.text(incomplete, "reason").startsWith("pdp-cloud was not compared: "));
        replies.put("/control-plane", SPEC.replace("list_roles", "all_roles"));
        JsonObject changed = report();
        assertEquals("found", Json.text(changed, "result"));
        assertEquals(Json.text(incomplete, "reason"), Json.text(changed, "reason"));
        assertEquals("[\"`control-plane`: 1 operation changed\"]", changed.get("lines").toString());
    }

    private JsonObject report() throws IOException, InterruptedException {
        String output = CompareLiveSpecs.output(compare());
        assertEquals(1, output.lines().count());
        return Json.parse(output.substring("report=".length()));
    }

    @Test
    void writesASummaryWithTheDetails() throws Exception {
        replies.put("/control-plane", SPEC.replace("/roles", "/gr`oups\\n# title"));
        String summary = CompareLiveSpecs.summary(compare());
        assertTrue(summary.contains("- `operation added: GET /gr'oups # title`\n"), summary);
        assertTrue(summary.contains("**pdp-cloud**: same as pinned\n"), summary);
    }
}
