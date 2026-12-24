package io.permit.client.internal.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

class JsonInputTest {
    @Test
    void keepsEveryDigitOfANumber() {
        Map<String, ?> values =
                JsonInput.parse(
                        """
                        {"safe": 1, "above": 9007199254740993, "long": 9223372036854775807,
                         "big": 9223372036854775808, "negative": -9223372036854775809,
                         "decimal": 0.1234567890123456789, "scale": 12.30, "exponent": 1e3}\
                        """,
                        JsonInput::object);
        assertEquals(1L, values.get("safe"));
        assertEquals(9007199254740993L, values.get("above"));
        assertEquals(Long.MAX_VALUE, values.get("long"));
        assertEquals(new BigInteger("9223372036854775808"), values.get("big"));
        assertEquals(new BigInteger("-9223372036854775809"), values.get("negative"));
        assertEquals(new BigDecimal("0.1234567890123456789"), values.get("decimal"));
        assertEquals(new BigDecimal("12.30"), values.get("scale"));
        assertEquals(new BigDecimal("1e3"), values.get("exponent"));
    }

    @Test
    void rejectsANumberWithTooManyDigits() {
        String digits = "9".repeat(1001);
        JsonFormatException error =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("[" + digits + "]", JsonInput::value));
        assertEquals("the reply has a number with too many digits", error.getMessage());
    }

    @Test
    void refusesHalfOfASurrogatePair() {
        String half = "\\ud800";
        for (String json :
                List.of("\"" + half + "\"", "[\"a" + half + "b\"]", "{\"" + half + "\": 1}")) {
            assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::value));
        }
        assertEquals("\ud83d\ude00", JsonInput.parse("\"\\ud83d\\ude00\"", JsonInput::string));
        assertThrows(
                JsonFormatException.class, () -> JsonInput.parse("\"\\udfff\"", JsonInput::string));
        String name = "{\"" + half + "\": 1, \"key\": \"a\"}";
        assertThrows(
                JsonFormatException.class,
                () -> JsonInput.parse(name, JsonInput.field("Example", "key", JsonInput::string)));
        assertEquals("\ud7ff\ue000", JsonInput.parse("\"\\ud7ff\\ue000\"", JsonInput::string));
    }

    @Test
    void readsNestedValuesThatCannotBeChanged() {
        Map<String, ?> values =
                JsonInput.parse(
                        "{\"list\": [1, null, {\"a\": true}], \"none\": null, \"text\": \"x\"}",
                        JsonInput::object);
        assertEquals(Arrays.asList(1L, null, Map.of("a", true)), values.get("list"));
        assertTrue(values.containsKey("none"));
        assertNull(values.get("none"));
        assertEquals(List.of("list", "none", "text"), List.copyOf(values.keySet()));
        assertThrows(UnsupportedOperationException.class, () -> values.remove("text"));
        List<?> list = (List<?>) values.get("list");
        assertThrows(UnsupportedOperationException.class, () -> list.remove(0));
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-22T18:33:40+00:00, 2026-12-22T18:33:40Z",
        "2026-12-22T18:33:40Z, 2026-12-22T18:33:40Z",
        "2026-12-22T18:33:40, 2026-12-22T18:33:40Z",
        "2026-12-22T18:33:40.123456, 2026-12-22T18:33:40.123456Z",
        "2026-12-22T18:33:40.123456789+02:00, 2026-12-22T16:33:40.123456789Z",
    })
    void readsATimeWithoutAZoneAsUtc(String text, Instant expected) {
        assertEquals(expected, JsonInput.parse("\"" + text + "\"", JsonInput::instant));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"yesterday\"", "\"2026-12-22\"", "\"\"", "1766428420", "null"})
    void rejectsWhatIsNotATime(String json) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::instant));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"1\"", "1.5", "1.0", "1e3", "9223372036854775808", "true", "null"})
    void rejectsWhatIsNotAnInteger(String json) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::integer));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"true\"", "1", "null", "[]", "TRUE"})
    void rejectsWhatIsNotABoolean(String json) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::bool));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "true", "null", "{}", "['a']"})
    void rejectsWhatIsNotAString(String json) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::string));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "{}{}", "{} x", "[1,]", "{\"a\":1", "<html>"})
    void rejectsTextThatIsNotOneJsonValue(String text) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(text, JsonInput::value));
    }

    @Test
    void limitsTheNesting() {
        String deep = "[".repeat(300) + "]".repeat(300);
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(deep, JsonInput::value));
    }

    @Test
    void readsNoDeeperThanItsLimit() {
        String deepest = "[".repeat(220) + "]".repeat(220);
        JsonInput.parse(deepest, JsonInput::value);
        String deeper = "[" + deepest + "]";
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(deeper, JsonInput::value));
    }

    @Test
    void errorNamesTheModelAndTheFieldAndNotTheValue() {
        JsonFormatException error =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("{\"inner\": {\"id\": [\"private\"]}}", this::outer));
        assertEquals("Outer.inner: Inner.id must be a string", error.getMessage());
        assertNull(error.getCause());
        JsonFormatException missing =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("{\"inner\": {}}", this::outer));
        assertEquals("Outer.inner: Inner.id is missing", missing.getMessage());
    }

    private String outer(JsonInput in) {
        return model(in, "Outer", "inner", input -> model(input, "Inner", "id", JsonInput::string));
    }

    private static String model(
            JsonInput in, String model, String field, JsonInput.Decoder<String> decoder) {
        String value = null;
        in.beginObject(model);
        while (in.hasNext()) {
            if (in.nextName().equals(field)) {
                value = in.read(decoder);
            } else {
                in.skip();
            }
        }
        String result = in.required(field, value);
        in.endObject();
        return result;
    }

    @Test
    void malformedTextGivesNoQuoteOfIt() {
        JsonFormatException error =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("{\"private\": oops}", JsonInput::object));
        assertFalse(error.getMessage().contains("private"), error.getMessage());
        assertNull(error.getCause());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"a\": 1, \"a\": 1}",
                "{\"a\": null, \"a\": 1}",
                "{\"a\": 1, \"\\u0061\": 1}",
                "{\"b\": [{\"a\": 1, \"a\": 1}]}"
            })
    void refusesANameThatIsThereTwice(String json) {
        assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, JsonInput::object));
        assertThrows(
                JsonFormatException.class,
                () -> JsonInput.parse(json, JsonInput.map(JsonInput::value)));
    }

    @Test
    void refusesAFieldThatIsThereTwiceInAModel() {
        JsonInput.Decoder<Boolean> model =
                in -> {
                    in.beginObject("Thing");
                    while (in.hasNext()) {
                        in.nextName();
                        in.skip();
                    }
                    in.endObject();
                    return true;
                };
        assertTrue(JsonInput.parse("{\"a\": {\"b\": 1}, \"b\": 1}", model));
        assertTrue(JsonInput.parse("[{\"a\": 1}, {\"a\": 1}]", JsonInput.list(model)).get(1));
        var error =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("{\"a\": 1, \"b\": 1, \"a\": 1}", model));
        assertEquals("Thing.a is there twice", error.getMessage());
    }

    @Test
    void readsAListThatIsInAPage() {
        JsonInput.Decoder<List<String>> list = JsonInput.listOrPage(JsonInput::string);
        assertEquals(List.of("a"), JsonInput.parse("[\"a\"]", list));
        assertEquals(
                List.of("a"),
                JsonInput.parse("{\"total_count\": 1, \"data\": [\"a\"], \"x\": {}}", list));
        assertThrows(JsonFormatException.class, () -> JsonInput.parse("{\"x\": 1}", list));
        assertThrows(JsonFormatException.class, () -> JsonInput.parse("\"a\"", list));
    }

    @Test
    void readsAListThatIsInAnObject() {
        JsonInput.Decoder<List<String>> list = JsonInput.listIn("roles", JsonInput::string);
        assertEquals(List.of("a"), JsonInput.parse("{\"x\": {}, \"roles\": [\"a\"]}", list));
        assertEquals(List.of("a"), JsonInput.parse("{\"roles\": {\"data\": [\"a\"]}}", list));
        var error = assertThrows(JsonFormatException.class, () -> JsonInput.parse("{}", list));
        assertEquals("List.roles is missing", error.getMessage());
        for (String json : List.of("{\"roles\": null}", "[\"a\"]", "null")) {
            assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, list), json);
        }
    }

    @Test
    void readsTheCountsOfAPage() {
        JsonInput.Decoder<JsonPage<String>> page = JsonInput.page(JsonInput::string);
        assertEquals(
                new JsonPage<>(List.of("a"), 3L, 2L),
                JsonInput.parse(
                        "{\"page_count\": 2, \"data\": [\"a\"], \"total_count\": 3}", page));
        JsonPage<String> none = new JsonPage<>(List.of("a"), null, null);
        assertEquals(none, JsonInput.parse("[\"a\"]", page));
        assertEquals(none, JsonInput.parse("{\"data\": [\"a\"], \"total_count\": null}", page));
        var error =
                assertThrows(
                        JsonFormatException.class,
                        () -> JsonInput.parse("{\"data\": [], \"total_count\": \"3\"}", page));
        assertEquals("Page.total_count must be an integer", error.getMessage());
        for (String json : List.of("{\"data\": null}", "{\"total_count\": 1}", "null")) {
            assertThrows(JsonFormatException.class, () -> JsonInput.parse(json, page), json);
        }
    }

    @Test
    void readsOneTextOrAList() {
        assertEquals(List.of("a"), JsonInput.parse("\"a\"", JsonInput::strings));
        assertEquals(List.of("a", "b"), JsonInput.parse("[\"a\", \"b\"]", JsonInput::strings));
        assertThrows(JsonFormatException.class, () -> JsonInput.parse("1", JsonInput::strings));
    }

    @Test
    void readsNullOnlyWhereItIsAllowed() {
        assertNull(JsonInput.parse("null", in -> in.nullable(JsonInput::string)));
        assertThrows(
                JsonFormatException.class,
                () -> JsonInput.parse("[null]", JsonInput.list(JsonInput::string)));
        assertThrows(
                JsonFormatException.class,
                () -> JsonInput.parse("{\"a\": null}", JsonInput.map(JsonInput::string)));
    }
}
