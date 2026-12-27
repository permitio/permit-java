package io.permit.client.internal.json;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/** Checks and copies the values that a caller passes, so that a model cannot change later. */
public final class JsonValues {
    /** Values nested deeper than this are refused. */
    static final int MAX_DEPTH = 200;

    private static final BigInteger LEAST_STORED = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger GREATEST_STORED =
            BigInteger.ONE.shiftLeft(Long.SIZE).subtract(BigInteger.ONE);

    private final String field;
    private final boolean stored;

    private JsonValues(String field, boolean stored) {
        this.field = field;
        this.stored = stored;
    }

    /**
     * Returns a text unchanged, unless it is blank.
     *
     * @param field the name of the field, for the errors
     * @param value the text
     * @return the text
     * @throws IllegalArgumentException if the text is empty or has only spaces
     */
    public static String notBlank(String field, String value) {
        if (Objects.requireNonNull(value, field).isBlank()) {
            throw new IllegalArgumentException(field + " is blank");
        }
        return value;
    }

    /**
     * Copies an object with any content, at every depth, for a request that stores it.
     *
     * @param field the name of the field, for the errors
     * @param values the object to copy
     * @return a copy that cannot be changed, with the number types that a reply gives
     * @throws IllegalArgumentException if JSON has no form for a value, or a number is outside
     *     -2^63 to 2^64-1. The message does not quote the value.
     */
    public static Map<String, @Nullable Object> copy(
            String field, Map<String, ? extends @Nullable Object> values) {
        return new JsonValues(field, true).object(values, 1);
    }

    /**
     * Copies an object as {@link #copy(String, Map)} does, for a request that stores nothing, such
     * as a decision. A number can have any size.
     *
     * @param field the name of the field, for the errors
     * @param values the object to copy
     * @return a copy that cannot be changed, with the number types that a reply gives
     * @throws IllegalArgumentException if JSON has no form for a value. The message does not quote
     *     the value.
     */
    public static Map<String, @Nullable Object> copyWithAnyNumber(
            String field, Map<String, ? extends @Nullable Object> values) {
        return new JsonValues(field, false).object(values, 1);
    }

    /**
     * Copies a list.
     *
     * @param <T> the type of an item
     * @param items the list to copy
     * @return a copy that cannot be changed
     * @throws NullPointerException if an item is null
     */
    public static <T> List<T> copy(List<? extends T> items) {
        return List.copyOf(items);
    }

    /**
     * Copies a map and keeps its order.
     *
     * @param <T> the type of a value
     * @param members the map to copy
     * @return a copy that cannot be changed
     * @throws NullPointerException if a key or a value is null
     */
    public static <T> Map<String, T> copy(Map<String, ? extends T> members) {
        Map<String, T> copy = new LinkedHashMap<>();
        members.forEach((key, value) ->
                copy.put(
                        Objects.requireNonNull(key, "key"),
                        Objects.requireNonNull(value, "value")));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Copies a list and each of its items.
     *
     * @param <T> the type of an item
     * @param items the list to copy
     * @param copy copies an item
     * @return a copy that cannot be changed
     */
    public static <T> List<T> copy(List<T> items, UnaryOperator<T> copy) {
        return items.stream().map(copy).toList();
    }

    /**
     * Copies a map and each of its values, and keeps its order.
     *
     * @param <T> the type of a value
     * @param members the map to copy
     * @param copy copies a value
     * @return a copy that cannot be changed
     */
    public static <T> Map<String, T> copy(Map<String, T> members, UnaryOperator<T> copy) {
        Map<String, T> copies = new LinkedHashMap<>();
        members.forEach((key, value) -> copies.put(key, copy.apply(value)));
        return copy(copies);
    }

    private Map<String, @Nullable Object> object(Map<?, ?> values, int depth) {
        Map<String, @Nullable Object> copy = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (!(key instanceof String name)) {
                throw new IllegalArgumentException(field + " holds a key that is no text");
            }
            copy.put(name, value(value, depth));
        });
        return Collections.unmodifiableMap(copy);
    }

    private @Nullable Object value(@Nullable Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException(field + " holds values that are nested too deep");
        }
        if (value instanceof Map<?, ?> members) return object(members, depth + 1);
        if (value instanceof List<?> items) {
            List<@Nullable Object> copy = new ArrayList<>();
            for (Object item : items) copy.add(value(item, depth + 1));
            return Collections.unmodifiableList(copy);
        }
        if (value == null
                || value instanceof String
                || value instanceof Boolean
                || value instanceof Long) {
            return value;
        }
        if (value instanceof BigDecimal decimal) return checked(decimal);
        if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }
        if (value instanceof BigInteger integer) {
            return integer.bitLength() < Long.SIZE ? integer.longValue() : checked(integer);
        }
        if (value instanceof Double || value instanceof Float) {
            try {
                return checked(new BigDecimal(value.toString()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        field + " holds NaN or an infinity, which JSON does not have", e);
            }
        }
        throw new IllegalArgumentException(
                field
                        + " holds a "
                        + value.getClass().getName()
                        + ". Use text, a number, a boolean, a List, a Map or null.");
    }

    private Number checked(Number number) {
        if (number.toString().length() > JsonInput.MAX_DIGITS) {
            throw new IllegalArgumentException(field + " holds a number with too many digits");
        }
        if (stored && !fits(number)) {
            throw new IllegalArgumentException(
                    field
                            + " holds a number outside -2^63 to 2^64-1. Send a larger number"
                            + " as text.");
        }
        return number;
    }

    private static boolean fits(Number number) {
        if (number instanceof BigDecimal decimal && decimal.scale() != 0) {
            // With a fraction or an exponent, the value counts as a double.
            double read = decimal.doubleValue();
            return read > -0x1p63 && read < 0x1p64;
        }
        BigInteger integer = new BigInteger(number.toString());
        return integer.compareTo(LEAST_STORED) >= 0 && integer.compareTo(GREATEST_STORED) <= 0;
    }
}
