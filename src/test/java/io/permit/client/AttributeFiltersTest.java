package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceActionCreate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** The text of a value is the one that the API stores when this client saves the same value. */
class AttributeFiltersTest {
    static Stream<Arguments> values() {
        return Stream.of(
                Arguments.of("Gold & more", "Gold & more"),
                Arguments.of("", ""),
                Arguments.of(true, "true"),
                Arguments.of(false, "false"),
                Arguments.of(10, "10"),
                Arguments.of((short) -3, "-3"),
                Arguments.of(Long.MAX_VALUE, "9223372036854775807"),
                Arguments.of(new BigInteger("9223372036854775808"), "9223372036854775808"),
                Arguments.of(10.0, "10.0"),
                Arguments.of(-0.0, "0.0"),
                Arguments.of(0.5, "0.5"),
                Arguments.of(0.1f, "0.1"),
                Arguments.of(-1.5e-7, "-0.00000015"),
                Arguments.of(2e-44, "0.00000000000000000000000000000000000000000002"),
                Arguments.of(1e7, "10000000.0"),
                Arguments.of(1e15, "1000000000000000.0"),
                // A request has these two without a fraction, so the API stores integers.
                Arguments.of(12345678.0, "12345678"),
                Arguments.of(9999999999999998.0, "9999999999999998"),
                Arguments.of(new BigDecimal("12345678.0"), "12345678.0"),
                Arguments.of(1e16, "10000000000000000"),
                Arguments.of(1.5e19, "15000000000000000000"),
                Arguments.of(new BigDecimal("10"), "10"),
                Arguments.of(new BigDecimal("12.30"), "12.3"),
                Arguments.of(new BigDecimal("1e3"), "1000.0"),
                Arguments.of(new BigDecimal("0.1234567890123456789"), "0.12345678901234568"));
    }

    @ParameterizedTest
    @MethodSource("values")
    void writesAValueAsTheApiStoresIt(Object value, String text) {
        ResourceActionListOptions options =
                ResourceActionListOptions.builder().attributeEquals("a", value).build();
        assertEquals(Map.of("a", text), options.attributes());
    }

    @ParameterizedTest
    @MethodSource("values")
    void agreesWithTheNumberInARequest(Object value, String text) {
        if (!(value instanceof Number)) return;
        ResourceActionCreate create =
                ResourceActionCreate.builder("k", "n").attributes(Map.of("a", value)).build();
        String body = JsonOutput.write(create, ModelAccess.codecs().encodeResourceActionCreate());
        String sent = body.replaceFirst(".*\"a\":([^,}]+).*", "$1");
        // The API reads a number as a decimal only if it has a fraction or an exponent.
        if (sent.matches("-?[0-9]+")) {
            assertEquals(sent, text);
        } else {
            assertEquals(Double.parseDouble(sent) + 0.0, Double.parseDouble(text), body);
            boolean fraction = Math.abs(Double.parseDouble(sent)) < 1e16;
            assertEquals(fraction, text.contains("."), body);
        }
    }

    @Test
    void takesANumberOfAnySize() {
        ResourceActionListOptions options =
                ResourceActionListOptions.builder().attributeEquals("a", 2e23).build();
        assertEquals(Map.of("a", "200000000000000000000000"), options.attributes());
    }

    static Stream<Object> otherValues() {
        return Stream.of(
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY,
                new BigDecimal("1e400"),
                List.of("gold"),
                Map.of("tier", "gold"),
                'a');
    }

    @ParameterizedTest
    @MethodSource("otherValues")
    void refusesAValueThatNoAttributeCanEqual(Object value) {
        ResourceActionListOptions.Builder builder = ResourceActionListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.attributeEquals("a", value));
        assertEquals(Map.of(), builder.build().attributes());
    }

    @Test
    void refusesABlankOrInvalidNameAndASecondValue() {
        ResourceActionListOptions.Builder builder =
                ResourceActionListOptions.builder().attributeEquals("tier", "gold");
        for (String name : List.of("", " ", "\t", "\ud83d")) {
            assertThrows(
                    IllegalArgumentException.class, () -> builder.attributeEquals(name, "gold"));
        }
        String message =
                assertThrows(
                                IllegalArgumentException.class,
                                () -> builder.attributeEquals("tier", "silver"))
                        .getMessage();
        assertTrue(message.contains("tier"), message);
        assertEquals(Map.of("tier", "gold"), builder.build().attributes());
    }

    @Test
    void aBuilderDoesNotChangeOptionsThatItBuilt() {
        ResourceActionListOptions.Builder builder =
                ResourceActionListOptions.builder().attributeEquals("a", 1);
        ResourceActionListOptions options = builder.build();
        builder.attributeEquals("b", 2);
        assertEquals(Map.of("a", "1"), options.attributes());
        assertThrows(UnsupportedOperationException.class, () -> options.attributes().put("c", "3"));
    }
}
