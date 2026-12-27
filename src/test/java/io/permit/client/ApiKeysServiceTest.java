package io.permit.client;

import static io.permit.client.internal.StubServer.drop;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.ApiKeyCreate;
import io.permit.client.model.ApiKeyObjectType;
import io.permit.client.model.ApiKeyRead;
import io.permit.client.model.MemberAccessLevel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;

@Timeout(60)
class ApiKeysServiceTest {
    private static final String SECRET = "opaque-secret-of-the-key";
    private static final String LISTED =
            """
            {"id": "k1", "organization_id": "o", "object_type": "env", "access_level": "admin",
             "owner_type": "member", "created_at": "2026-01-01T00:00:00Z"}
            """;
    private static final String KEY =
            LISTED.replace("\"id\"", "\"secret\": \"" + SECRET + "\", \"id\"");

    private StubServer server;
    private Permit permit;
    private ApiKeysService apiKeys;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, KEY));
        // Without a scope, to show that no call looks it up.
        permit = Permit.builder().apiKey("canary-canary-canary").apiUrl(server.url()).build();
        apiKeys = permit.apiKeys();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private String onlyLine() {
        assertEquals(1, server.requests().size());
        return server.requests().get(0).line();
    }

    private static void assertHoldsSecret(ApiKeyRead key) {
        assertEquals("k1", key.id());
        assertEquals(SECRET, key.secret().reveal());
        assertFalse(key.toString().contains(SECRET), key.toString());
    }

    @Test
    void listsKeysWithFilters() {
        server.then(
                reply(200, "{\"data\": [" + LISTED + "], \"total_count\": 7, \"page_count\": 7}"));
        ApiKeyListOptions options =
                ApiKeyListOptions.builder()
                        .page(ListOptions.builder().page(2).perPage(1).build())
                        .objectType(ApiKeyObjectType.ENV)
                        .projectId("a b")
                        .build();
        Page<ApiKeyRead> page = apiKeys.list(options);
        assertEquals(7, page.totalCount());
        assertEquals("k1", page.items().get(0).id());
        assertNull(page.items().get(0).secret());
        assertEquals(
                "GET /v2/api-key?object_type=env&proj_id=a%20b&page=2&per_page=1 HTTP/1.1",
                onlyLine());
    }

    @Test
    void readsAllKeysWithFilters() {
        server.then(
                reply(200, "{\"data\": [" + LISTED + "], \"total_count\": 1, \"page_count\": 1}"),
                reply(200, "{\"data\": [], \"total_count\": 1, \"page_count\": 0}"));
        ApiKeyListOptions options = ApiKeyListOptions.builder().projectId("p1").build();
        assertEquals(1, apiKeys.all(options).stream().count());
        assertEquals(
                "GET /v2/api-key?proj_id=p1&page=1&per_page=100 HTTP/1.1",
                server.requests().get(0).line());
    }

    @Test
    void getsKey() {
        assertHoldsSecret(apiKeys.get("a b"));
        assertEquals("GET /v2/api-key/a%20b HTTP/1.1", onlyLine());
    }

    @Test
    void refusesTheIdThatLeadsToTheScopeOfTheKey() {
        String message =
                assertThrows(IllegalArgumentException.class, () -> apiKeys.get("scope"))
                        .getMessage();
        assertTrue(message.contains("getScope"), message);
        assertEquals(List.of(), server.requests());
        apiKeys.delete("scope");
        assertEquals("DELETE /v2/api-key/scope HTTP/1.1", onlyLine());
    }

    @Test
    void getsKeyOfEnvironment() {
        assertHoldsSecret(apiKeys.getEnvironmentKey("my project", "my env"));
        assertEquals("GET /v2/api-key/my%20project/my%20env HTTP/1.1", onlyLine());
    }

    @Test
    void createsKey() {
        ApiKeyCreate create =
                ApiKeyCreate.builder("o")
                        .accessLevel(MemberAccessLevel.READ)
                        .objectType(ApiKeyObjectType.ORG)
                        .build();
        assertHoldsSecret(apiKeys.create(create));
        assertEquals("POST /v2/api-key HTTP/1.1", onlyLine());
        assertEquals(
                "{\"access_level\":\"read\",\"object_type\":\"org\",\"organization_id\":\"o\"}",
                server.requests().get(0).body());
    }

    @Test
    void deletesKey() {
        server.then(reply(204, ""));
        apiKeys.delete("a b");
        assertEquals("DELETE /v2/api-key/a%20b HTTP/1.1", onlyLine());
    }

    @Test
    void rotatesSecret() {
        assertHoldsSecret(apiKeys.rotateSecret("a b"));
        assertEquals("POST /v2/api-key/a%20b/rotate-secret HTTP/1.1", onlyLine());
        assertEquals("", server.requests().get(0).body());
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void rotatesOnceAfterErrorStatus(int status) {
        server.then(reply(status, "{}", "Retry-After: 0"));
        assertThrows(PermitApiException.class, () -> apiKeys.rotateSecret("k1"));
        assertEquals(1, server.requests().size());
    }

    @Test
    void rotatesOnceWithoutReply() {
        server.then(drop());
        assertThrows(PermitConnectionException.class, () -> apiKeys.rotateSecret("k1"));
        assertEquals(1, server.requests().size());
    }

    @Test
    void leavesSecretOutOfErrorForUnusableReply() {
        server.then(reply(200, "{\"secret\": \"" + SECRET + "\", \"id\": 1}"));
        UnexpectedResponseException failure =
                assertThrows(UnexpectedResponseException.class, () -> apiKeys.rotateSecret("k1"));
        assertFalse(failure.toString().contains(SECRET), failure.toString());
    }
}
