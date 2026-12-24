package io.permit.client.internal.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

class JsonValuesTest {
    private static Object nestedLists(int count) {
        Object value = List.of();
        for (int i = 1; i < count; i++) value = List.of(value);
        return value;
    }

    @Test
    void copiesNoDeeperThanItsLimit() {
        JsonValues.copy("attributes", Map.of("a", nestedLists(200)));
        assertThrows(
                IllegalArgumentException.class,
                () -> JsonValues.copy("attributes", Map.of("a", nestedLists(201))));
    }

    static Stream<Number> numbersThatFit() {
        return Stream.of(
                Long.MIN_VALUE,
                new BigInteger("-9223372036854775808"),
                new BigDecimal("-9223372036854775808"),
                new BigInteger("18446744073709551615"),
                new BigDecimal("18446744073709551615"),
                Math.nextUp(-0x1p63),
                Math.nextDown(0x1p64),
                // It is sent as 1.8446744E19, which is a little less.
                0x1p64f,
                new BigDecimal("18446744073709550591.5"),
                new BigDecimal("1.5E+19"),
                new BigDecimal("1E-400"),
                0.5);
    }

    @ParameterizedTest
    @MethodSource("numbersThatFit")
    void copiesANumberThatFits(Number number) {
        Object copy = JsonValues.copy("attributes", Map.of("a", number)).get("a");
        assertEquals(new BigDecimal(number.toString()), new BigDecimal(copy.toString()));
    }

    static Stream<Number> numbersThatDoNotFit() {
        return Stream.of(
                new BigInteger("-9223372036854775809"),
                new BigDecimal("-9223372036854775809"),
                new BigInteger("18446744073709551616"),
                new BigDecimal("18446744073709551616"),
                0x1p64,
                Math.nextUp(0x1p64f),
                1e20,
                Double.MAX_VALUE,
                -Double.MAX_VALUE,
                Float.MAX_VALUE,
                new BigDecimal("100000000000000000000.5"),
                new BigDecimal("1E+400"),
                new BigDecimal("-1E+2000000000"),
                // As a double, each of these is -2^63 or 2^64, which is refused.
                -0x1p63,
                new BigDecimal("-9223372036854775807.5"),
                new BigDecimal("18446744073709550592.0"),
                new BigDecimal("18446744073709551615.0"),
                new BigDecimal("18446744073709551615.5"));
    }

    @ParameterizedTest
    @MethodSource({"numbersThatFit", "numbersThatDoNotFit"})
    void copiesAnyNumberForARequestThatStoresNothing(Number number) {
        Map<String, Object> values = Map.of("a", List.of(number));
        Object copy = JsonValues.copyWithAnyNumber("context", values).get("a");
        assertEquals("[" + new BigDecimal(number.toString()) + "]", copy.toString());
    }

    @ParameterizedTest
    @MethodSource("numbersThatDoNotFit")
    void refusesANumberThatDoesNotFit(Number number) {
        for (Object value : List.of(number, List.of(number), Map.of("b", List.of(number)))) {
            IllegalArgumentException error =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> JsonValues.copy("attributes", Map.of("a", value)));
            assertEquals(
                    "attributes holds a number outside -2^63 to 2^64-1. Send a larger number as"
                            + " text.",
                    error.getMessage());
        }
    }
}
