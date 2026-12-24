package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsConfigUpdate;
import io.permit.client.model.ElementsType;
import io.permit.client.model.MappingRule;
import io.permit.client.model.MappingRuleHttpMethod;
import io.permit.client.model.MappingRuleUpdate;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigSecret;
import io.permit.client.model.ProxyConfigUpdate;
import io.permit.client.model.Secret;
import io.permit.client.model.WebhookCreateWithElements;
import io.permit.client.model.WebhookUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The length from which each kind of secret is hidden, on create and on update. */
@Timeout(120)
class SecretsLimitTest {
    private static final String HIDDEN = "[REDACTED]";

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "{}"));
        permit =
                Permit.builder()
                        .environment(name -> null)
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .pdpUrl(server.url())
                        .scope("p", "e")
                        .retry(RetryPolicy.none())
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    /** Checks what an error says that repeats a text. */
    private void check(String expected, String repeated, Runnable call) {
        server.then(reply(400, "{\"message\":\"it has <" + repeated + "> in it\"}"));
        PermitApiException failure = assertThrows(PermitApiException.class, call::run);
        assertEquals("it has <" + expected + "> in it", failure.detail());
    }

    private void rule(String header, String repeated, String expected) {
        Map<String, String> headers = Map.of("X-Match", header);
        MappingRuleHttpMethod get = MappingRuleHttpMethod.GET;
        check(
                expected,
                repeated,
                () ->
                        permit.proxyConfigs()
                                .create(
                                        ProxyConfigCreate.builder("k", "n")
                                                .clearAuthMechanism()
                                                .clearSecret()
                                                .mappingRules(
                                                        List.of(
                                                                MappingRule.builder(get, "/x", "r")
                                                                        .headers(headers)
                                                                        .build()))
                                                .build()));
        check(
                expected,
                repeated,
                () ->
                        permit.proxyConfigs()
                                .update(
                                        "k",
                                        ProxyConfigUpdate.builder()
                                                .mappingRules(
                                                        List.of(
                                                                MappingRuleUpdate.builder(
                                                                                get, "/x", "r")
                                                                        .headers(headers)
                                                                        .build()))
                                                .build()));
    }

    private void secret(ProxyConfigSecret secret, String repeated, String expected) {
        check(
                expected,
                repeated,
                () ->
                        permit.proxyConfigs()
                                .create(
                                        ProxyConfigCreate.builder("k", "n")
                                                .secret(secret)
                                                .build()));
        check(
                expected,
                repeated,
                () ->
                        permit.proxyConfigs()
                                .update("k", ProxyConfigUpdate.builder().secret(secret).build()));
    }

    private void webhook(String url, String token, String repeated, String expected) {
        check(
                expected,
                repeated,
                () ->
                        permit.elementsConfigs()
                                .create(
                                        ElementsConfigCreate.builder(
                                                        "k",
                                                        "n",
                                                        ElementsType.USER_MANAGEMENT,
                                                        Map.of(),
                                                        Map.of())
                                                .webhook(
                                                        WebhookCreateWithElements.builder(url)
                                                                .bearerToken(Secret.of(token))
                                                                .build())
                                                .build()));
        check(
                expected,
                repeated,
                () ->
                        permit.elementsConfigs()
                                .update(
                                        "k",
                                        ElementsConfigUpdate.builder(Map.of())
                                                .webhook(
                                                        WebhookUpdate.builder(url)
                                                                .bearerToken(Secret.of(token))
                                                                .build())
                                                .build()));
    }

    @ParameterizedTest
    @CsvSource({
        "1234567, 1234567, 1234567",
        "12345678, 12345678, [REDACTED]",
        "Bearer 1234567, 1234567, 1234567",
        "Bearer 12345678, 12345678, [REDACTED]",
        "Basic 1234567, 1234567, 1234567",
        "Basic 12345678, 12345678, [REDACTED]",
        "Token 1234567, 1234567, 1234567",
        "token  12345678, 12345678, [REDACTED]",
        "Token 1, Token 1, Token 1",
        "Token 12, Token 12, [REDACTED]"
    })
    void hidesAHeaderFromEightCharacters(String header, String repeated, String expected) {
        rule(header, repeated, expected);
    }

    @Test
    void hidesASecretAtAnyLength() {
        secret(ProxyConfigSecret.bearer("#"), "#", HIDDEN);
        secret(ProxyConfigSecret.bearer("Bearer #"), "#", HIDDEN);
        secret(ProxyConfigSecret.basic("u", "#"), "#", HIDDEN);
        secret(ProxyConfigSecret.basic("u", "#"), "dTojX", HIDDEN + "X");
        secret(ProxyConfigSecret.headers(Map.of("A", "#")), "#", HIDDEN);
        secret(ProxyConfigSecret.headers(Map.of("A", "Token #")), "#", HIDDEN);
    }

    @Test
    void hidesAWebhookAtAnyLength() {
        webhook("https://a.b", "#", "#", HIDDEN);
        webhook("https://a.b", "Bearer #", "#", HIDDEN);
        webhook("#", "token-1", "#", HIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "  ", "          "})
    void neverHidesABlankValue(String blank) {
        rule(blank, "a b", "a b");
        rule("Bearer" + blank, "a b", "a b");
        secret(ProxyConfigSecret.bearer(blank), "a b", "a b");
        secret(ProxyConfigSecret.basic("u", blank), "a b", "a b");
        secret(ProxyConfigSecret.headers(Map.of("A", blank)), "a b", "a b");
        webhook(blank, blank, "a b", "a b");
    }

    @Test
    void secretsKeepTheirEqualityAndJson() {
        assertEquals(Secret.of("x"), Secret.of("x"));
        assertNotEquals(Secret.of("x"), Secret.of("y"));
        assertEquals("x".hashCode(), Secret.of("x").hashCode());

        Map<String, String> headers = Map.of("A", "x");
        ProxyConfigSecret text = ProxyConfigSecret.basic("u", "x");
        ProxyConfigSecret map = ProxyConfigSecret.headers(headers);
        assertEquals(ProxyConfigSecret.bearer("u:x"), text);
        assertEquals(ProxyConfigSecret.headers(Map.of("A", "x")), map);
        assertNotEquals(text, map);
        assertEquals(Objects.hash("u:x", null), text.hashCode());
        assertEquals(Objects.hash(null, headers), map.hashCode());

        secret(text, "a", "a");
        secret(map, "a", "a");
        assertEquals(
                "{\"auth_mechanism\":\"Basic\",\"secret\":\"u:x\"}",
                server.requests().get(1).body());
        assertEquals(
                "{\"auth_mechanism\":\"Headers\",\"secret\":{\"A\":\"x\"}}",
                server.requests().get(3).body());
        webhook("https://a.b", "x", "a", "a");
        assertEquals(
                "{\"roles_to_levels\":{},"
                        + "\"webhook\":{\"bearer_token\":\"x\",\"url\":\"https://a.b\"}}",
                server.requests().get(5).body());
    }
}
