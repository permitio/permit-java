package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsConfigRead;
import io.permit.client.model.ElementsConfigUpdate;
import io.permit.client.model.ElementsType;
import io.permit.client.model.Secret;
import io.permit.client.model.WebhookCreateWithElements;
import io.permit.client.model.WebhookUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Timeout(60)
class ElementsConfigsServiceTest {
    private static final String CONFIG =
            """
            {"key": "members", "id": "1", "name": "Members", "elements_type": "user_management",
             "is_active": true, "settings": {}, "roles_to_levels": {}, "organization_id": "o",
             "project_id": "p", "environment_id": "e", "created_at": "2026-01-01T00:00:00Z",
             "updated_at": "2026-01-01T00:00:00Z"}
            """;

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(500, "{}"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsAPage() {
        server.then(reply(200, "{\"data\": [" + CONFIG + "], \"total_count\": 1}"));

        Page<ElementsConfigRead> page =
                permit.elementsConfigs().list(ListOptions.builder().perPage(5).build());

        assertEquals("members", page.items().get(0).key());
        assertEquals("GET /v2/elements/p/e/config?page=1&per_page=5 HTTP/1.1", line(0));
    }

    @Test
    void listsAllFromAPlainArray() {
        server.then(reply(200, "[" + CONFIG + "]"), reply(200, "[]"));

        assertEquals(
                1, permit.elementsConfigs().all(ListOptions.builder().build()).stream().count());
        assertEquals("GET /v2/elements/p/e/config?page=1&per_page=100 HTTP/1.1", line(0));
    }

    @Test
    void getsOne() {
        server.then(reply(200, CONFIG));

        assertEquals("members", permit.elementsConfigs().get("a b").key());
        assertEquals("GET /v2/elements/p/e/config/a%20b HTTP/1.1", line(0));
    }

    @Test
    void createsOneWithoutShowingTheWebhookToken() {
        server.then(reply(200, CONFIG));
        ElementsConfigCreate config =
                ElementsConfigCreate.builder(
                                "members",
                                "Members",
                                ElementsType.USER_MANAGEMENT,
                                Map.of("theme", "dark"),
                                Map.of("LEVEL_1", List.of("admin")))
                        .webhook(
                                WebhookCreateWithElements.builder("https://hook")
                                        .bearerToken(Secret.of("secret-hook"))
                                        .build())
                        .build();

        permit.elementsConfigs().create(config);

        assertFalse(config.toString().contains("secret-hook"), config.toString());
        assertEquals("POST /v2/elements/p/e/config HTTP/1.1", line(0));
        assertEquals(
                "{\"elements_type\":\"user_management\",\"key\":\"members\","
                        + "\"name\":\"Members\",\"roles_to_levels\":{\"LEVEL_1\":[\"admin\"]},"
                        + "\"settings\":{\"theme\":\"dark\"},\"webhook\":"
                        + "{\"bearer_token\":\"secret-hook\",\"url\":\"https://hook\"}}",
                server.requests().get(0).body());
    }

    @Test
    void updatesOne() {
        server.then(reply(200, CONFIG));

        ElementsConfigUpdate update =
                ElementsConfigUpdate.builder(Map.of("LEVEL_1", List.of("admin")))
                        .name("New")
                        .settings(Map.of("theme", "dark"))
                        .webhook(WebhookUpdate.builder("https://hook").build())
                        .build();

        permit.elementsConfigs().update("a b", update);

        assertEquals("PATCH /v2/elements/p/e/config/a%20b HTTP/1.1", line(0));
        assertEquals(
                "{\"name\":\"New\",\"roles_to_levels\":{\"LEVEL_1\":[\"admin\"]},"
                        + "\"settings\":{\"theme\":\"dark\"},"
                        + "\"webhook\":{\"url\":\"https://hook\"}}",
                server.requests().get(0).body());
    }

    @Test
    void deletesOne() {
        server.then(reply(204, ""));

        permit.elementsConfigs().delete("a b");

        assertEquals("DELETE /v2/elements/p/e/a%20b HTTP/1.1", line(0));
    }

    @Test
    void hidesTheWebhookThatAnErrorReplyRepeats() {
        String url = "https://hook.example/secret-path";
        String message = "{\"message\": \"cannot send secret-hook to " + url + "\"}";
        server.then(reply(400, message), reply(400, message));
        ElementsConfigCreate create =
                ElementsConfigCreate.builder(
                                "members",
                                "Members",
                                ElementsType.USER_MANAGEMENT,
                                Map.of("admin", List.of("admin")),
                                Map.of())
                        .webhook(
                                WebhookCreateWithElements.builder(url)
                                        .bearerToken(Secret.of("secret-hook"))
                                        .build())
                        .build();
        ElementsConfigUpdate update =
                ElementsConfigUpdate.builder(Map.of())
                        .webhook(
                                WebhookUpdate.builder(url)
                                        .bearerToken(Secret.of("secret-hook"))
                                        .build())
                        .build();

        PermitApiException refused =
                assertThrows(
                        PermitApiException.class, () -> permit.elementsConfigs().create(create));
        assertEquals("cannot send [REDACTED] to [REDACTED]", refused.detail());
        refused =
                assertThrows(
                        PermitApiException.class,
                        () -> permit.elementsConfigs().update("members", update));
        assertEquals("cannot send [REDACTED] to [REDACTED]", refused.detail());
    }

    private PermitApiException refusedUpdate(String message, String token) {
        server.then(reply(400, "{\"message\": \"" + message + "\"}"));
        ElementsConfigUpdate update =
                ElementsConfigUpdate.builder(Map.of())
                        .webhook(
                                WebhookUpdate.builder("https://hook")
                                        .bearerToken(Secret.of(token))
                                        .build())
                        .build();
        return assertThrows(
                PermitApiException.class, () -> permit.elementsConfigs().update("members", update));
    }

    @Test
    void hidesAShortWebhookTokenAndOneWithoutItsScheme() {
        assertEquals("cannot use [REDACTED]", refusedUpdate("cannot use pw7", "pw7").detail());
        assertEquals(
                "cannot use [REDACTED]", refusedUpdate("cannot use pw7", "Bearer pw7").detail());
    }

    @Test
    void aBlankWebhookTokenDoesNotGarbleAnError() {
        assertEquals("cannot use it", refusedUpdate("cannot use it", " ").detail());
    }

    @ParameterizedTest
    @ValueSource(ints = {10, 198, 199, 200})
    void sendsSettingsOfAnyDepthThatTheModelTakes(int depth) {
        server.then(reply(200, CONFIG));
        Object value = "x";
        for (int i = 1; i < depth; i++) value = Map.of("a", value);
        ElementsConfigUpdate update =
                ElementsConfigUpdate.builder(Map.of()).settings(Map.of("a", value)).build();
        assertEquals("members", permit.elementsConfigs().update("members", update).key());
    }

    private String line(int request) {
        return server.requests().get(request).line();
    }
}
