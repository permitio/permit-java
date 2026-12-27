package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.AuthMechanism;
import io.permit.client.model.MappingRule;
import io.permit.client.model.MappingRuleHttpMethod;
import io.permit.client.model.MappingRuleUpdate;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigRead;
import io.permit.client.model.ProxyConfigSecret;
import io.permit.client.model.ProxyConfigUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

@Timeout(60)
class ProxyConfigsServiceTest {
    private static final String HIDDEN = "opaque-credential";

    /** The base64 form of {@code user:opaque-credential}. */
    private static final String BASE64 = "dXNlcjpvcGFxdWUtY3JlZGVudGlhbA==";

    private final Lines log = new Lines();
    private StubServer server;
    private Permit permit;
    private ProxyConfigsService proxyConfigs;

    private static final class Lines implements System.Logger {
        private final List<String> lines = new CopyOnWriteArrayList<>();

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
            lines.add(text + " " + thrown);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... values) {
            lines.add(values == null ? format : MessageFormat.format(format, values));
        }
    }

    /** Each type of secret, its auth mechanism and its JSON. */
    static Stream<Arguments> secrets() {
        return Stream.of(
                Arguments.of(
                        ProxyConfigSecret.bearer(HIDDEN),
                        AuthMechanism.BEARER,
                        "\"" + HIDDEN + "\""),
                Arguments.of(
                        ProxyConfigSecret.basic("user", HIDDEN),
                        AuthMechanism.BASIC,
                        "\"user:" + HIDDEN + "\""),
                Arguments.of(
                        ProxyConfigSecret.headers(Map.of("X-Key", HIDDEN)),
                        AuthMechanism.HEADERS,
                        "{\"X-Key\":\"" + HIDDEN + "\"}"));
    }

    private static String config(String mechanism, String secret) {
        return """
        {"id": "c1", "organization_id": "o", "project_id": "p", "environment_id": "e",
         "key": "stripe", "name": "Stripe", "auth_mechanism": %s, "secret": %s,
         "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}
        """
                .formatted(mechanism, secret);
    }

    private static String config(AuthMechanism mechanism, String secret) {
        return config("\"" + mechanism.value() + "\"", secret);
    }

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, config(AuthMechanism.BEARER, "\"" + HIDDEN + "\"")));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .logger(log)
                        .build();
        proxyConfigs = permit.proxyConfigs();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
        assertFalse(log.lines.toString().contains(HIDDEN), log.lines.toString());
    }

    private static void assertHidden(Object value) {
        assertFalse(value.toString().contains(HIDDEN), value.toString());
    }

    @Test
    void listsProxyConfigs() {
        server.then(reply(200, "[" + config(AuthMechanism.BASIC, "\"user:" + HIDDEN + "\"") + "]"));
        Page<ProxyConfigRead> page =
                proxyConfigs.list(ListOptions.builder().page(2).perPage(5).build());
        assertEquals("user:" + HIDDEN, page.items().get(0).secret().revealText());
        assertHidden(page);
        assertHidden(page.items());
        assertEquals(
                "GET /v2/facts/p/e/proxy_configs?page=2&per_page=5 HTTP/1.1",
                server.requests().get(0).line());
    }

    @Test
    void readsAllProxyConfigs() {
        server.then(reply(200, "[" + config("null", "null") + "]"), reply(200, "[]"));
        List<ProxyConfigRead> all = proxyConfigs.all(ListOptions.DEFAULT).stream().toList();
        assertEquals(1, all.size());
        assertNull(all.get(0).secret());
        assertNull(all.get(0).authMechanism());
        assertEquals(
                "GET /v2/facts/p/e/proxy_configs?page=1&per_page=100 HTTP/1.1",
                server.requests().get(0).line());
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void getsEveryTypeOfSecret(ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        server.then(reply(200, config(mechanism, json)));
        ProxyConfigRead config = proxyConfigs.get("a b");
        assertEquals(mechanism, config.authMechanism());
        assertEquals(secret.revealText(), config.secret().revealText());
        assertEquals(secret.revealHeaders(), config.secret().revealHeaders());
        assertHidden(config);
        assertHidden(config.secret());
        assertEquals(
                "GET /v2/facts/p/e/proxy_configs/a%20b HTTP/1.1", server.requests().get(0).line());
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void createsWithEveryTypeOfSecret(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        ProxyConfigCreate create =
                ProxyConfigCreate.builder("stripe", "Stripe")
                        .authMechanism(mechanism)
                        .secret(secret)
                        .build();
        assertHidden(create);
        assertEquals("c1", proxyConfigs.create(create).id());
        StubServer.Request request = server.requests().get(0);
        assertEquals("POST /v2/facts/p/e/proxy_configs HTTP/1.1", request.line());
        assertTrue(request.body().contains("\"secret\":" + json), "the body has no secret");
        assertTrue(request.body().contains("\"auth_mechanism\":\"" + mechanism.value() + "\""));
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void updatesWithEveryTypeOfSecret(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        ProxyConfigUpdate update =
                ProxyConfigUpdate.builder().authMechanism(mechanism).secret(secret).build();
        assertHidden(update);
        assertEquals("c1", proxyConfigs.update("a b", update).id());
        StubServer.Request request = server.requests().get(0);
        assertEquals("PATCH /v2/facts/p/e/proxy_configs/a%20b HTTP/1.1", request.line());
        assertEquals(
                "{\"auth_mechanism\":\"" + mechanism.value() + "\",\"secret\":" + json + "}",
                request.body());
    }

    private static ProxyConfigCreate.Builder stripe() {
        return ProxyConfigCreate.builder("stripe", "Stripe");
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void sendsTheAuthMechanismOfTheSecret(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        String credential =
                "\"auth_mechanism\":\"" + mechanism.value() + "\",%s\"secret\":" + json + "}";
        proxyConfigs.create(stripe().secret(secret).build());
        proxyConfigs.update("stripe", ProxyConfigUpdate.builder().secret(secret).build());
        assertEquals(
                "{" + credential.formatted("\"key\":\"stripe\",\"name\":\"Stripe\","),
                server.requests().get(0).body());
        assertEquals("{" + credential.formatted(""), server.requests().get(1).body());
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void refusesAnotherAuthMechanismThanThatOfTheSecret(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        List<ProxyConfigCreate.Builder> creates = new ArrayList<>();
        List<ProxyConfigUpdate.Builder> updates = new ArrayList<>();
        creates.add(stripe().secret(secret).clearAuthMechanism());
        updates.add(ProxyConfigUpdate.builder().secret(secret).clearAuthMechanism());
        for (AuthMechanism other :
                List.of(AuthMechanism.BASIC, AuthMechanism.BEARER, AuthMechanism.HEADERS)) {
            if (other.equals(mechanism)) continue;
            creates.add(stripe().secret(secret).authMechanism(other));
            updates.add(ProxyConfigUpdate.builder().secret(secret).authMechanism(other));
        }
        assertEquals(3, creates.size());
        for (ProxyConfigCreate.Builder create : creates) {
            var refused = assertThrows(IllegalStateException.class, create::build);
            assertTrue(refused.getMessage().contains(mechanism.value()), refused.getMessage());
            assertHidden(refused);
        }
        for (ProxyConfigUpdate.Builder update : updates) {
            assertThrows(IllegalStateException.class, update::build);
        }
    }

    @Test
    void sendsAnAuthMechanismThatThisVersionDoesNotKnow() {
        proxyConfigs.update(
                "stripe",
                ProxyConfigUpdate.builder()
                        .authMechanism(AuthMechanism.of("Digest"))
                        .secret(ProxyConfigSecret.basic("user", HIDDEN))
                        .build());
        assertTrue(server.requests().get(0).body().contains("\"auth_mechanism\":\"Digest\""));
    }

    @Test
    void aBuilderFollowsAChangedSecret() {
        ProxyConfigUpdate.Builder update = ProxyConfigUpdate.builder();
        update.secret(ProxyConfigSecret.basic("user", HIDDEN)).build();
        proxyConfigs.update("stripe", update.secret(ProxyConfigSecret.bearer(HIDDEN)).build());
        assertTrue(server.requests().get(0).body().contains("\"auth_mechanism\":\"Bearer\""));
    }

    /** The mask stands for a secret of any kind, and the update keeps that secret. */
    @ParameterizedTest
    @ValueSource(strings = {"user:" + HIDDEN, "********"})
    void anUpdateWithTheTextThatWasReadKeepsTheAuthMechanism(String text) {
        server.then(reply(200, config(AuthMechanism.BASIC, "\"" + text + "\"")));
        ProxyConfigRead read = proxyConfigs.get("stripe");
        proxyConfigs.update("stripe", ProxyConfigUpdate.builder().secret(read.secret()).build());
        proxyConfigs.update(
                "stripe",
                ProxyConfigUpdate.builder().secret(ProxyConfigSecret.bearer("********")).build());
        assertEquals("{\"secret\":\"" + text + "\"}", server.requests().get(1).body());
        assertEquals("{\"secret\":\"********\"}", server.requests().get(2).body());
    }

    @Test
    void aCreateWithAUserNameAndPasswordThatWereReadNeedsTheAuthMechanism() {
        server.then(reply(200, config(AuthMechanism.BASIC, "\"user:" + HIDDEN + "\"")));
        ProxyConfigRead read = proxyConfigs.get("stripe");
        ProxyConfigCreate copy = stripe().secret(read.secret()).build();
        assertHidden(assertThrows(IllegalArgumentException.class, () -> proxyConfigs.create(copy)));
        assertEquals(1, server.requests().size());
        proxyConfigs.create(
                stripe().secret(read.secret()).authMechanism(read.authMechanism()).build());
        assertTrue(server.requests().get(1).body().contains("\"auth_mechanism\":\"Basic\""));
    }

    @Test
    void refusesASecretWithoutACredential() {
        for (Executable secret :
                List.<Executable>of(
                        () -> ProxyConfigSecret.bearer(""),
                        () -> ProxyConfigSecret.bearer("  "),
                        () -> ProxyConfigSecret.basic("", ""),
                        () -> ProxyConfigSecret.basic("  ", "  "),
                        () -> ProxyConfigSecret.headers(Map.of()),
                        () -> ProxyConfigSecret.headers(Map.of("X-Region", "eu", "X-Key", "")),
                        () -> ProxyConfigSecret.headers(Map.of("X-Key", "  ")))) {
            String message = assertThrows(IllegalArgumentException.class, secret).getMessage();
            assertTrue(message.contains("clearSecret"), message);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"\"",
                "\"  \"",
                "\":\"",
                "\"  :  \"",
                "{}",
                "{\"X-Region\": \"eu\", \"X-Key\": \"\"}",
                "{\"X-Key\": \"  \"}"
            })
    void sendsNoSecretWithoutACredentialThatWasRead(String json) {
        AuthMechanism mechanism =
                json.startsWith("{") ? AuthMechanism.HEADERS : AuthMechanism.BASIC;
        server.then(reply(200, config(mechanism, json)));
        ProxyConfigRead read = proxyConfigs.get("stripe");
        ProxyConfigCreate create =
                stripe().secret(read.secret()).authMechanism(read.authMechanism()).build();
        ProxyConfigUpdate update = ProxyConfigUpdate.builder().secret(read.secret()).build();
        assertThrows(IllegalArgumentException.class, () -> proxyConfigs.create(create));
        assertThrows(IllegalArgumentException.class, () -> proxyConfigs.update("stripe", update));
        assertEquals(1, server.requests().size());
    }

    @Test
    void sendsAUserNameOrAPasswordAlone() {
        for (ProxyConfigSecret secret :
                List.of(ProxyConfigSecret.basic("key", ""), ProxyConfigSecret.basic("", "key"))) {
            proxyConfigs.update("stripe", ProxyConfigUpdate.builder().secret(secret).build());
        }
        assertTrue(server.requests().get(0).body().contains("\"secret\":\"key:\""));
        assertTrue(server.requests().get(1).body().contains("\"secret\":\":key\""));
    }

    @Test
    void clearsCredential() {
        proxyConfigs.update(
                "stripe", ProxyConfigUpdate.builder().clearAuthMechanism().clearSecret().build());
        assertEquals("{\"auth_mechanism\":null,\"secret\":null}", server.requests().get(0).body());
    }

    @Test
    void deletesProxyConfig() {
        server.then(reply(204, ""));
        proxyConfigs.delete("a b");
        assertEquals(
                "DELETE /v2/facts/p/e/proxy_configs/a%20b HTTP/1.1",
                server.requests().get(0).line());
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void hidesSecretThatAnErrorReplyRepeats(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        String repeated = json.replace("\"", "'");
        String message = "{\"message\": \"cannot use " + repeated + "\"}";
        String fields =
                "{\"detail\": [{\"loc\": [\"body\", \"secret\"], \"msg\": \"cannot use "
                        + repeated
                        + "\", \"type\": \"value_error\"}]}";
        server.then(reply(400, message), reply(422, fields), reply(400, message));
        ProxyConfigCreate create =
                ProxyConfigCreate.builder("stripe", "Stripe")
                        .authMechanism(mechanism)
                        .secret(secret)
                        .build();
        assertHidden(assertThrows(PermitApiException.class, () -> proxyConfigs.create(create)));
        ValidationException invalid =
                assertThrows(ValidationException.class, () -> proxyConfigs.create(create));
        assertHidden(invalid);
        assertHidden(invalid.errors());
        ProxyConfigUpdate update =
                ProxyConfigUpdate.builder().authMechanism(mechanism).secret(secret).build();
        assertHidden(
                assertThrows(
                        PermitApiException.class, () -> proxyConfigs.update("stripe", update)));
    }

    @ParameterizedTest
    @ValueSource(strings = {HIDDEN, BASE64})
    void hidesPartOrBase64OfBasicSecretThatAnErrorReplyRepeats(String repeated) {
        String message =
                "{\"message\": \"cannot use %1$s\", \"additional_info\": {\"%1$s\": [\"%1$s\"]}}"
                        .formatted(repeated);
        server.then(reply(400, message), reply(400, message));
        ProxyConfigSecret secret = ProxyConfigSecret.basic("user", HIDDEN);
        ProxyConfigCreate create =
                ProxyConfigCreate.builder("stripe", "Stripe")
                        .authMechanism(AuthMechanism.BASIC)
                        .secret(secret)
                        .build();
        PermitApiException refused =
                assertThrows(PermitApiException.class, () -> proxyConfigs.create(create));
        Map<String, Object> info = Map.of("[REDACTED]", List.of("[REDACTED]"));
        assertFalse(refused.toString().contains(repeated), refused.toString());
        assertEquals(info, refused.additionalInfo());
        ProxyConfigUpdate update = ProxyConfigUpdate.builder().secret(secret).build();
        refused =
                assertThrows(PermitApiException.class, () -> proxyConfigs.update("stripe", update));
        assertFalse(refused.toString().contains(repeated), refused.toString());
        assertEquals(info, refused.additionalInfo());
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void leavesSecretOutOfErrorForUnusableReply(
            ProxyConfigSecret secret, AuthMechanism mechanism, String json) {
        server.then(
                reply(200, config(mechanism, json).replace("\"c1\"", "1")),
                reply(200, config(mechanism, "[" + json + "]")));
        for (int i = 0; i < 2; i++) {
            assertHidden(
                    assertThrows(
                            UnexpectedResponseException.class, () -> proxyConfigs.get("stripe")));
        }
        assertEquals("[REDACTED]", secret.toString());
    }

    @Test
    void hidesHeadersOfMappingRulesThatAnErrorReplyRepeats() {
        String message = "{\"message\": \"cannot match " + HIDDEN + "\"}";
        server.then(reply(400, message), reply(400, message));
        Map<String, String> headers = Map.of("Authorization", HIDDEN);
        ProxyConfigCreate create =
                ProxyConfigCreate.builder("stripe", "Stripe")
                        .clearAuthMechanism()
                        .clearSecret()
                        .mappingRules(
                                List.of(
                                        MappingRule.builder(
                                                        MappingRuleHttpMethod.GET, "/x", "charge")
                                                .headers(headers)
                                                .build()))
                        .build();
        assertHidden(assertThrows(PermitApiException.class, () -> proxyConfigs.create(create)));
        ProxyConfigUpdate update =
                ProxyConfigUpdate.builder()
                        .mappingRules(
                                List.of(
                                        MappingRuleUpdate.builder(
                                                        MappingRuleHttpMethod.GET, "/x", "charge")
                                                .headers(headers)
                                                .build()))
                        .build();
        assertHidden(
                assertThrows(
                        PermitApiException.class, () -> proxyConfigs.update("stripe", update)));
    }

    private static ProxyConfigUpdate matching(String value) {
        return ProxyConfigUpdate.builder()
                .mappingRules(
                        List.of(
                                MappingRuleUpdate.builder(MappingRuleHttpMethod.GET, "/x", "charge")
                                        .headers(Map.of("X-Match", value))
                                        .build()))
                .build();
    }

    private PermitApiException refusedUpdate(String message, ProxyConfigUpdate update) {
        server.then(reply(400, "{\"id\": \"4f1a-81c1\", \"message\": \"" + message + "\"}"));
        return assertThrows(PermitApiException.class, () -> proxyConfigs.update("stripe", update));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "a", " ", "            ", "true", "Bearer 1"})
    void aPlainHeaderOfAMappingRuleDoesNotGarbleAnError(String value) {
        PermitApiException refused = refusedUpdate("field 1 of a rule is true", matching(value));
        assertEquals("field 1 of a rule is true", refused.detail());
        assertEquals("4f1a-81c1", refused.requestId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer ", "Basic ", "token  "})
    void hidesTheCredentialOfAHeaderWithoutItsScheme(String scheme) {
        String message = "cannot use " + HIDDEN;
        assertHidden(refusedUpdate(message, matching(scheme + HIDDEN)));
        ProxyConfigSecret secret =
                ProxyConfigSecret.headers(Map.of("Authorization", scheme + HIDDEN));
        assertHidden(refusedUpdate(message, ProxyConfigUpdate.builder().secret(secret).build()));
    }

    @Test
    void hidesAShortSecret() {
        for (ProxyConfigSecret secret :
                List.of(
                        ProxyConfigSecret.bearer("pw7"),
                        ProxyConfigSecret.basic("user", "pw7"),
                        ProxyConfigSecret.basic("", "pw7"),
                        ProxyConfigSecret.headers(Map.of("X-Key", "pw7")),
                        ProxyConfigSecret.headers(Map.of("X-Key", "Token pw7")))) {
            ProxyConfigUpdate update = ProxyConfigUpdate.builder().secret(secret).build();
            assertEquals("cannot use [REDACTED]", refusedUpdate("cannot use pw7", update).detail());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", " ", "java"})
    void keepsTheCauseOfAFailureWithAPlainHeader(String value) throws IOException {
        server.close();
        PermitConnectionException failure =
                assertThrows(
                        PermitConnectionException.class,
                        () -> proxyConfigs.update("stripe", matching(value)));
        assertNotNull(failure.getCause());
    }
}
