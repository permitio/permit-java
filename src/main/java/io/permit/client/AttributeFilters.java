package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The attribute values that a list filters by. The API compares the text of a stored value, so each
 * value is kept as the text that the API stores when this client saves the same value.
 */
final class AttributeFilters {
    /** The API stores a decimal of a whole number below this with ".0", and others without. */
    private static final double FIRST_WITHOUT_FRACTION = 1e16;

    /** Any double can be told from its neighbours with this many digits. */
    private static final int MAX_DIGITS = 17;

    private AttributeFilters() {}

    /** Adds a filter to those of a builder. */
    static void add(Map<String, String> filters, String name, Object value) {
        Arguments.notBlank("attribute name", name);
        Objects.requireNonNull(value, "value");
        // The API would read a second value for the same name in place of the first.
        if (filters.containsKey(name)) {
            throw new IllegalArgumentException(
                    "There is already a value for the attribute " + ModelText.oneLine(name));
        }
        filters.put(name, text(value));
    }

    /** Adds each filter to a query. */
    static Query addTo(Query query, Map<String, String> filters) {
        filters.forEach((name, text) -> query.add("attr_" + name, text));
        return query;
    }

    /** Returns what options print for their filters, which can hold personal data. */
    static String print(Map<String, String> filters) {
        return filters.isEmpty() ? "{}" : String.valueOf(ModelText.hidden(filters));
    }

    private static String text(Object value) {
        // A request takes values of the same types, and limits its numbers.
        Object sent =
                JsonValues.copyWithAnyNumber("attribute", Map.of("value", value)).get("value");
        if (sent instanceof List || sent instanceof Map) {
            throw new IllegalArgumentException(
                    "An attribute filter takes a text, a number or a boolean");
        }
        String json = String.valueOf(sent);
        boolean decimal =
                sent instanceof BigDecimal && json.chars().anyMatch(c -> c == '.' || c == 'E');
        return decimal ? decimal(Double.parseDouble(json)) : json;
    }

    /** Writes a decimal as the API does, which rounds each one to a double. */
    private static String decimal(double value) {
        if (Double.isInfinite(value)) {
            throw new IllegalArgumentException("The attribute value is too large for the API");
        }
        BigDecimal exact = new BigDecimal(value);
        BigDecimal shortest = exact;
        // Before Java 19, Double.toString can give more digits than are needed.
        for (int digits = 1; digits <= MAX_DIGITS; digits++) {
            shortest = exact.round(new MathContext(digits));
            if (shortest.doubleValue() == value) break;
        }
        boolean whole = shortest.scale() <= 0 && Math.abs(value) < FIRST_WITHOUT_FRACTION;
        return shortest.toPlainString() + (whole ? ".0" : "");
    }
}
