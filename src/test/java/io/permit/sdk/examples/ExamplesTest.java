package io.permit.sdk.examples;

import static org.junit.jupiter.api.Assertions.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.permit.sdk.Permit;
import io.permit.sdk.PermitConfig;
import io.permit.sdk.PermitContext;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.enforcement.CheckQuery;
import io.permit.sdk.enforcement.GetUserPermissionsQuery;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.util.List;

class ExamplesTest {
    private HttpServer server;
    private String baseUrl;
    private Permit permit;
    private volatile String path;
    private volatile String method;
    private volatile String auth;
    private volatile String body;
    private volatile String response = "{\"allow\":true}";
    private volatile int status = 200;
    private static final User USER = User.fromString("alice");
    private static final Resource DOCUMENT = Resource.fromString("document:notes");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::decide);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/gateway///";
        permit = client(false);
    }

    private Permit client(boolean debug) {
        PermitContext context =
                new PermitContext.Builder().withEnvironment("org", "project", "env").build();
        PermitConfig config =
                new PermitConfig.Builder("sample-only")
                        .withApiUrl(baseUrl)
                        .withPdpAddress(baseUrl)
                        .withContext(context)
                        .withDebugMode(debug)
                        .build();
        return new Permit(config);
    }

    private void decide(HttpExchange exchange) throws IOException {
        try (exchange) {
            path = exchange.getRequestURI().getPath();
            method = exchange.getRequestMethod();
            auth = exchange.getRequestHeaders().getFirst("Authorization");
            body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
            if (status == 302) {
                exchange.getResponseHeaders().set("Location", "/redirect");
            }
            byte[] bytes = response.getBytes(UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private JsonObject sent() {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void basicPermissionUsesTheConfiguredPdp(boolean allow) throws Exception {
        response = "{\"allow\":" + allow + "}";
        BasicPermissionCheckExample example = new BasicPermissionCheckExample(permit);
        assertEquals(allow, example.checkPermission("alice", "read", "document"));
        assertEquals("/gateway/allowed", path);
        assertEquals("POST", method);
        assertEquals("Bearer sample-only", auth);
        assertEquals("alice", sent().getAsJsonObject("user").get("key").getAsString());
        assertEquals("read", sent().get("action").getAsString());
        JsonObject resource = sent().getAsJsonObject("resource");
        assertEquals("document", resource.get("type").getAsString());
        assertEquals("default", resource.get("tenant").getAsString());
    }

    @Test
    void advancedPermissionSendsAttributesAndTenant() throws Exception {
        var example = new AdvancedPermissionCheckExample(permit);
        assertTrue(example.checkPermissionWithAttributes("alice", "plan", "office"));
        JsonObject user = sent().getAsJsonObject("user");
        JsonObject resource = sent().getAsJsonObject("resource");
        assertEquals(
                "engineering", user.getAsJsonObject("attributes").get("department").getAsString());
        assertEquals("office", resource.get("tenant").getAsString());
        assertEquals("plan", resource.get("key").getAsString());
        assertEquals(
                "internal",
                resource.getAsJsonObject("attributes").get("classification").getAsString());
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201})
    void userSyncDistinguishesCreateAndUpdate(int code) throws Exception {
        status = code;
        response = "{\"key\":\"alice\"}";
        var result = new UserSyncExample(permit).syncUserWithProfile("alice", "alice@example.com");
        assertEquals(code == 201, result.wasCreated());
        assertEquals("alice", result.getResult().key);
        assertEquals("PUT", method);
        assertEquals("/gateway/v2/facts/project/env/users/alice", path);
        assertEquals("Bearer sample-only", auth);
        assertEquals("alice@example.com", sent().get("email").getAsString());
        assertEquals("Alice", sent().get("first_name").getAsString());
        assertEquals(
                "engineering",
                sent().getAsJsonObject("attributes").get("department").getAsString());
    }

    @Test
    void bulkCheckKeepsInputOrder() throws Exception {
        response = "{\"allow\":[{\"allow\":false},{\"allow\":true}]}";
        boolean[] decisions =
                permit.bulkCheck(
                        List.of(
                                new CheckQuery(USER, "write", DOCUMENT),
                                new CheckQuery(USER, "read", DOCUMENT)));
        assertArrayEquals(new boolean[] {false, true}, decisions);
        assertEquals("/gateway/allowed/bulk", path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"allow\":[]}", "{\"allow\":[null]}"})
    void incompleteBulkResponsesAreRejected(String text) {
        response = text;
        assertThrows(
                IOException.class,
                () -> permit.bulkCheck(List.of(new CheckQuery(USER, "read", DOCUMENT))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{}", "{\"allow\":null}", "broken{"})
    void permissionChecksRequireAnExplicitDecision(String text) {
        response = text;
        assertThrows(IOException.class, () -> permit.check(USER, "read", DOCUMENT));
    }

    @Test
    void urlChecksUseTheirOwnEndpoint() throws Exception {
        assertTrue(permit.checkUrl(USER, "GET", "https://example.com", "office"));
        assertEquals("/gateway/allowed_url", path);
        assertEquals("office", sent().get("tenant").getAsString());
    }

    @Test
    void permissionsAndTenantQueriesSupportEmptyResults() throws Exception {
        response = "{}";
        assertTrue(permit.getUserPermissions(new GetUserPermissionsQuery(USER)).isEmpty());
        assertEquals("/gateway/user-permissions", path);
        response = "[]";
        assertTrue(permit.getUserTenants(USER).isEmpty());
        assertEquals("/gateway/user-tenants", path);
        response = "{\"allowed_tenants\":[]}";
        assertTrue(permit.checkInAllTenants(USER, "read", DOCUMENT).isEmpty());
    }

    @Test
    void redirectsFailWithoutFollowingTheLocation() {
        status = 302;
        var error = assertThrows(PermitApiError.class, () -> permit.check(USER, "read", DOCUMENT));
        assertEquals(302, error.getResponseCode());
        assertEquals("/gateway/allowed", path);
    }

    @Test
    @SuppressWarnings("deprecation") // getErrorObject stays covered until 3.0 removes it.
    void diagnosticLogsOmitCredentialsAndResponseBodies() throws Exception {
        status = 403;
        response = "{\"message\":\"private-reason\"}";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream previous = System.err;
        try (PrintStream output = new PrintStream(bytes, true, UTF_8)) {
            System.setErr(output);
            Permit debugClient = client(true);
            var error =
                    assertThrows(
                            PermitApiError.class, () -> debugClient.check(USER, "read", DOCUMENT));
            assertEquals(403, error.getResponseCode());
            assertEquals(response, error.getRawResponse());
            assertEquals("private-reason", error.getErrorObject().get("message"));
            assertFalse(error.getMessage().contains("private-reason"));
            assertThrows(
                    PermitApiError.class,
                    () ->
                            new UserSyncExample(debugClient)
                                    .syncUserWithProfile("alice", "alice@example.com"));
        } finally {
            System.setErr(previous);
        }
        String log = bytes.toString(UTF_8);
        assertTrue(log.contains("403"));
        assertFalse(log.contains("sample-only"));
        assertFalse(log.contains("alice"));
        assertFalse(log.contains("private-reason"));
    }
}
