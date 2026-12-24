package io.permit.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.internal.json.ModelCodecs;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What callers see of the models, through the codecs that the client uses. */
class ModelsTest {
    private static final ModelCodecs CODECS = ModelAccess.codecs();

    private static final String USER =
            """
            {"key": "anna", "id": "1", "organization_id": "2", "project_id": "3",
             "environment_id": "4", "created_at": "2026-12-22T18:33:40.123456",
             "updated_at": "2026-12-22T18:33:40+00:00", "email": null,
             "attributes": {"above": 9007199254740993, "exact": 12.30, "none": null}}\
            """;

    private static UserRead user(String json) {
        return JsonInput.parse(json, CODECS.decodeUserRead());
    }

    private static String json(UserUpdate update) {
        return JsonOutput.write(update, CODECS.encodeUserUpdate());
    }

    @Test
    void readsAUser() {
        UserRead user = user(USER);
        assertEquals("anna", user.key());
        assertNull(user.email());
        assertEquals(Instant.parse("2026-12-22T18:33:40.123456Z"), user.createdAt());
        assertEquals(Instant.parse("2026-12-22T18:33:40Z"), user.updatedAt());
        assertEquals(List.of(), user.roles());
        Map<String, ?> attributes = user.attributes();
        assertEquals(9007199254740993L, attributes.get("above"));
        assertEquals(new BigDecimal("12.30"), attributes.get("exact"));
        assertTrue(attributes.containsKey("none"));
        assertThrows(UnsupportedOperationException.class, () -> attributes.remove("none"));
    }

    @Test
    void aWrongTypeNamesTheFieldAndNotTheValue() {
        var error =
                assertThrows(
                        JsonFormatException.class,
                        () -> user(USER.replace("\"anna\"", "[\"private\"]")));
        assertEquals("UserRead.key must be a string", error.getMessage());
    }

    @Test
    void anUpdateTellsOmittedFromNullFromAValue() {
        assertEquals("{}", json(UserUpdate.builder().build()));
        assertEquals(
                "{\"first_name\":\"John\",\"last_name\":null}",
                json(UserUpdate.builder().firstName("John").clearLastName().build()));
        assertEquals("{\"email\":\"\"}", json(UserUpdate.builder().clearEmail().email("").build()));
        assertEquals(
                "{\"email\":null}", json(UserUpdate.builder().email("a").clearEmail().build()));
        assertEquals(
                "UserUpdate{firstName=[REDACTED], lastName=null}",
                UserUpdate.builder().firstName("John").clearLastName().build().toString());
    }

    @Test
    void attributesAreSentExactlyAndCopied() {
        List<Object> inner = new ArrayList<>(List.of(1));
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("list", inner);
        UserUpdate update = UserUpdate.builder().attributes(attributes).build();
        inner.add(2);
        attributes.clear();
        assertEquals("{\"attributes\":{\"list\":[1]}}", json(update));
        assertEquals(
                "{\"attributes\":{\"n\":9007199254740993}}",
                json(UserUpdate.builder().attributes(Map.of("n", 9007199254740993L)).build()));
        assertEquals(
                "{\"attributes\":{\"n\":0.1234567890123456789}}",
                json(
                        UserUpdate.builder()
                                .attributes(Map.of("n", new BigDecimal("0.1234567890123456789")))
                                .build()));
    }

    @Test
    void theItemsOfAListAreCopied() {
        Map<String, Object> key = new HashMap<>(Map.of("kid", "1"));
        Jwks keys = Jwks.builder(List.of(key)).build();
        key.put("kid", "2");
        assertEquals("{\"keys\":[{\"kid\":\"1\"}]}", JsonOutput.write(keys, Jwks::write));
        assertEquals("1", keys.keys().get(0).get("kid"));
        assertThrows(UnsupportedOperationException.class, () -> keys.keys().get(0).clear());
    }

    @Test
    void theItemsOfAMapAreCopied() {
        List<String> inner = new ArrayList<>(List.of("a"));
        Map<String, List<String>> copy = JsonValues.copy(Map.of("k", inner), JsonValues::copy);
        inner.add("b");
        assertEquals(Map.of("k", List.of("a")), copy);
        assertThrows(UnsupportedOperationException.class, copy::clear);
    }

    @Test
    void aBuilderCanBeUsedAgain() {
        UserCreate.Builder builder = UserCreate.builder("a").firstName("A");
        UserCreate first = builder.build();
        UserCreate second = builder.firstName("B").build();
        assertNotEquals(first, second);
        assertEquals(UserCreate.builder("a").firstName("A").build(), first);
    }

    @Test
    void anUnknownEnumValueIsKept() {
        AttributeType added = AttributeType.of("added_later");
        assertFalse(added.isKnown());
        assertEquals("added_later", added.value());
        assertEquals("added_later", added.toString());
        assertEquals(added, AttributeType.of("added_later"));
        assertEquals(added.hashCode(), AttributeType.of("added_later").hashCode());
        assertNotEquals(AttributeType.STRING, added);
        assertTrue(AttributeType.STRING.isKnown());
        assertSame(AttributeType.STRING, AttributeType.of("string"));
        assertThrows(NullPointerException.class, () -> AttributeType.of(null));
        assertEquals("\"added_later\"", JsonOutput.write(added, AttributeType::write));
        assertEquals(added, JsonInput.parse("\"added_later\"", AttributeType::read));
    }

    @Test
    void aSecretIsReadableAndDoesNotPrint() {
        Secret secret = Secret.of("a secret");
        assertEquals("a secret", secret.reveal());
        assertEquals("[REDACTED]", secret.toString());
        assertEquals(secret, Secret.of("a secret"));
        assertNotEquals(secret, Secret.of("another"));
        WebhookUpdate update =
                WebhookUpdate.builder("https://a.example/a-secret").bearerToken(secret).build();
        assertEquals("WebhookUpdate{bearerToken=[REDACTED], url=[REDACTED]}", update.toString());
        assertTrue(JsonOutput.write(update, WebhookUpdate::write).contains("\"a secret\""));
    }

    @Test
    void aToolThatPrintsFieldsDoesNotShowASecret() throws Exception {
        for (Object secret :
                List.of(
                        Secret.of("canary"),
                        ProxyConfigSecret.bearer("canary"),
                        ProxyConfigSecret.headers(Map.of("X-Key", "canary")))) {
            for (Field field : secret.getClass().getDeclaredFields()) {
                field.setAccessible(true);
                String text = String.valueOf(field.get(secret));
                assertFalse(text.contains("canary"), field + ": " + text);
            }
        }
    }

    @Test
    void printsTheDefinitionsOfAttributesAndNotTheirValues() {
        AttributeBlockEditable type = AttributeBlockEditable.builder(AttributeType.STRING).build();
        ResourceUpdate definitions = ResourceUpdate.builder().attributes(Map.of("a", type)).build();
        assertTrue(definitions.toString().contains("a=AttributeBlockEditable{"));
        UserUpdate values = UserUpdate.builder().attributes(Map.of("a", "b")).build();
        assertEquals("UserUpdate{attributes=[REDACTED]}", values.toString());
    }

    @Test
    void clearedSettingsPrintAsNull() {
        assertEquals(
                "ProjectUpdate{settings=null}",
                ProjectUpdate.builder().clearSettings().build().toString());
        assertEquals("ProjectUpdate{}", ProjectUpdate.builder().build().toString());
    }

    @Test
    void aProxySecretHasThreeForms() {
        assertEquals("\"t\"", secretJson(ProxyConfigSecret.bearer("t")));
        assertEquals("\"u:p:q\"", secretJson(ProxyConfigSecret.basic("u", "p:q")));
        ProxyConfigSecret headers = ProxyConfigSecret.headers(Map.of("X-Key", "k"));
        assertEquals("{\"X-Key\":\"k\"}", secretJson(headers));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfigSecret.basic("u:v", "p"));
        ProxyConfigSecret read = JsonInput.parse("{\"X-Key\": \"k\"}", ProxyConfigSecret::read);
        assertEquals(headers, read);
        assertEquals(headers.hashCode(), read.hashCode());
        assertEquals(Map.of("X-Key", "k"), read.revealHeaders());
        assertNull(read.revealText());
        assertEquals("[REDACTED]", read.toString());
        assertThrows(
                JsonFormatException.class, () -> JsonInput.parse("1", ProxyConfigSecret::read));
    }

    private static String secretJson(ProxyConfigSecret secret) {
        return JsonOutput.write(secret, ProxyConfigSecret::write);
    }
}
