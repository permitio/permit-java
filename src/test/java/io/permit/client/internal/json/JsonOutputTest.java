package io.permit.client.internal.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

class JsonOutputTest {
    @Test
    void writesEveryDigitOfANumber() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("int", 1);
        values.put("above", 9007199254740993L);
        values.put("big", new BigInteger("9223372036854775808"));
        values.put("decimal", new BigDecimal("0.1234567890123456789"));
        values.put("scale", new BigDecimal("12.30"));
        values.put("double", 0.1);
        values.put("float", 0.1f);
        assertEquals(
                "{\"int\":1,\"above\":9007199254740993,\"big\":9223372036854775808,"
                        + "\"decimal\":0.1234567890123456789,\"scale\":12.30,"
                        + "\"double\":0.1,\"float\":0.1}",
                write(values));
    }

    @Test
    void writesNestedValuesAndKeepsTextAsItIs() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("none", null);
        values.put("list", List.of(true, Map.of("a", "<b> & 'c' \u00e9 \ud83d\ude00")));
        assertEquals(
                "{\"none\":null,\"list\":[true,{\"a\":\"<b> & 'c' \u00e9 \ud83d\ude00\"}]}",
                write(values));
    }

    @Test
    void aCopyDoesNotFollowItsSource() {
        List<Object> inner = new ArrayList<>(List.of(1));
        Map<String, Object> source = new HashMap<>(Map.of("list", inner));
        Map<String, ?> copy = JsonValues.copy("attributes", source);
        inner.add(2);
        source.put("more", 3);
        assertEquals(Map.of("list", List.of(1L)), copy);
        assertThrows(UnsupportedOperationException.class, () -> copy.remove("list"));
    }

    @Test
    void aCopyEqualsWhatIsReadBack() {
        Map<String, Object> values = Map.of("i", 1, "s", (short) 2, "d", 0.5, "l", List.of(3L));
        Map<String, ?> copy = JsonValues.copy("attributes", values);
        assertEquals(copy, JsonInput.parse(write(copy), JsonInput::object));
    }

    static Stream<Object> notJson() {
        return Stream.of(
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Float.NaN,
                Instant.EPOCH,
                new Object(),
                new int[] {1},
                'c',
                Map.of(1, "a number as a key"));
    }

    @ParameterizedTest
    @MethodSource
    void notJson(Object value) {
        IllegalArgumentException error =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> JsonValues.copy("attributes", Map.of("a", List.of(value))));
        assertTrue(error.getMessage().startsWith("attributes holds "), error.getMessage());
    }

    @Test
    void anErrorDoesNotQuoteTheValue() {
        Object value =
                new Object() {
                    @Override
                    public String toString() {
                        return "private";
                    }
                };
        IllegalArgumentException error =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> JsonValues.copy("attributes", Map.of("a", value)));
        assertFalse(error.getMessage().contains("private"), error.getMessage());
    }

    @Test
    void rejectsANullKeyAndAValueThatContainsItself() {
        assertThrows(
                IllegalArgumentException.class,
                () -> JsonValues.copy("attributes", Collections.singletonMap(null, 1)));
        Map<String, Object> cycle = new HashMap<>();
        cycle.put("self", cycle);
        assertThrows(IllegalArgumentException.class, () -> JsonValues.copy("attributes", cycle));
    }

    @Test
    void leavesOutAMissingFieldAndWritesAClearedOne() {
        String json =
                JsonOutput.write(
                        "x",
                        (out, value) -> {
                            out.beginObject();
                            out.field("set", value, JsonOutput::string);
                            out.field("missing", null, JsonOutput::string);
                            out.field("cleared", null, true, JsonOutput::string);
                            out.field("replaced", value, true, JsonOutput::string);
                            out.field("kept", null, false, JsonOutput::string);
                            out.endObject();
                        });
        assertEquals("{\"set\":\"x\",\"cleared\":null,\"replaced\":\"x\"}", json);
    }

    @Test
    void refusesAMapThatChangesDuringTheCopy() {
        Map<String, Object> source = new HashMap<>();
        // Reading this list does what another thread could do at that moment.
        source.put(
                "list",
                new AbstractList<Object>() {
                    @Override
                    public Object get(int index) {
                        source.put("more", 1);
                        return 1;
                    }

                    @Override
                    public int size() {
                        return 1;
                    }
                });
        assertThrows(
                ConcurrentModificationException.class, () -> JsonValues.copy("attributes", source));
    }

    @Test
    void whatIsWrittenCanBeReadBackInsideAPage() {
        Map<String, Object> deepest = null;
        try {
            for (Map<String, Object> next = Map.of(); ; next = Map.of("a", next)) {
                JsonValues.copy("attributes", next);
                deepest = next;
            }
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("nested too deep"), e.getMessage());
        }
        String page = "{\"data\":[{\"user\":{\"attributes\":" + write(deepest) + "}}]}";
        assertEquals(1, JsonInput.parse(page, JsonInput.page(JsonInput::object)).items().size());
    }

    @Test
    void refusesANumberThatCannotBeReadBack() {
        String digits = "9".repeat(1000);
        Map<String, Object> longest = Map.of("a", new BigInteger(digits));
        Map<String, ?> copy = JsonValues.copyWithAnyNumber("attributes", longest);
        String json = JsonOutput.write(copy, JsonOutput::object);
        assertEquals(longest, JsonInput.parse(json, JsonInput::object));
        for (Number number : List.of(new BigInteger(digits + "9"), new BigDecimal("0." + digits))) {
            IllegalArgumentException error =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> JsonValues.copyWithAnyNumber("attributes", Map.of("a", number)));
            assertEquals("attributes holds a number with too many digits", error.getMessage());
        }
    }

    private static String write(Map<String, ?> values) {
        return JsonOutput.write(JsonValues.copy("attributes", values), JsonOutput::object);
    }
}
