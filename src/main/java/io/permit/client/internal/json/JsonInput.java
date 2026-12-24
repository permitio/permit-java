package io.permit.client.internal.json;

import io.permit.client.internal.gson.Strictness;
import io.permit.client.internal.gson.stream.JsonReader;
import io.permit.client.internal.gson.stream.JsonToken;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the values of a reply, exactly and strictly. An object that has a name twice is an error,
 * because parsers disagree about which one counts. Only a value that is skipped can have one.
 */
public final class JsonInput {
    /** The longest number that is read or written. Gson refuses one of 1,024 characters. */
    static final int MAX_DIGITS = 1000;

    // A reply holds the values that a caller wrote a few levels deeper.
    private static final int MAX_DEPTH = JsonValues.MAX_DEPTH + 20;

    private final JsonReader json;

    // The open models and the field that is being read in each, for the errors.
    private final Deque<String> models = new ArrayDeque<>();
    private final Deque<String> fields = new ArrayDeque<>();

    // The names that each open model had so far.
    private final Deque<Set<String>> names = new ArrayDeque<>();

    private JsonInput(String text) {
        json = new JsonReader(new StringReader(text));
        json.setStrictness(Strictness.STRICT);
        json.setNestingLimit(MAX_DEPTH);
    }

    /**
     * Reads one value.
     *
     * @param <T> the type of the value
     */
    @FunctionalInterface
    public interface Decoder<T extends @Nullable Object> {
        /**
         * Reads the next value.
         *
         * @param in the input
         * @return the value
         */
        T decode(JsonInput in);
    }

    private interface Read<T extends @Nullable Object> {
        T run() throws IOException;
    }

    /**
     * Reads a text that holds one value.
     *
     * @param <T> the type of the value
     * @param text the JSON text
     * @param decoder reads the value
     * @return the value
     * @throws JsonFormatException if the text is not JSON or not what the decoder expects
     */
    public static <T extends @Nullable Object> T parse(String text, Decoder<T> decoder) {
        JsonInput in = new JsonInput(text);
        T value = decoder.decode(in);
        if (in.peek() != JsonToken.END_DOCUMENT) throw in.error("is followed by more text");
        return value;
    }

    /**
     * Opens the object of a model.
     *
     * @param model the name of the model, for the errors
     */
    public void beginObject(String model) {
        expect(JsonToken.BEGIN_OBJECT, "an object");
        read(() -> {
            json.beginObject();
            return true;
        });
        models.addLast(model);
        fields.addLast("");
        names.addLast(new HashSet<>());
    }

    /** Closes the object of a model. */
    public void endObject() {
        read(() -> {
            json.endObject();
            return true;
        });
        models.removeLast();
        fields.removeLast();
        names.removeLast();
    }

    /**
     * Returns whether the open object or list has more to read.
     *
     * @return whether there is more
     */
    public boolean hasNext() {
        return read(json::hasNext);
    }

    /**
     * Reads the name of the next field of a model.
     *
     * @return the name
     */
    public String nextName() {
        String name = read(json::nextName);
        fields.removeLast();
        fields.addLast(name);
        if (!names.getLast().add(name)) throw error("is there twice");
        return name;
    }

    /** Leaves out the next value. */
    public void skip() {
        read(() -> {
            json.skipValue();
            return true;
        });
    }

    /**
     * Reads a value that must not be null.
     *
     * @param <T> the type of the value
     * @param decoder reads the value
     * @return the value
     */
    public <T> T read(Decoder<T> decoder) {
        return decoder.decode(this);
    }

    /**
     * Reads a value that can be null.
     *
     * @param <T> the type of the value
     * @param decoder reads a value that is not null
     * @return the value, or null
     */
    public <T> @Nullable T nullable(Decoder<T> decoder) {
        if (peek() != JsonToken.NULL) return decoder.decode(this);
        skip();
        return null;
    }

    /**
     * Returns the value of a field that the reply must have.
     *
     * @param <T> the type of the value
     * @param field the name of the field
     * @param value what was read, or null if the reply does not have the field
     * @return the value
     */
    public <T> T required(String field, @Nullable T value) {
        if (value != null) return value;
        throw missing(field);
    }

    /**
     * Fails unless the reply had a field that can be null.
     *
     * @param field the name of the field
     * @param found whether the reply had it
     */
    public void requirePresent(String field, boolean found) {
        if (!found) throw missing(field);
    }

    /**
     * Reads a text.
     *
     * @return the text
     */
    public String string() {
        expect(JsonToken.STRING, "a string");
        return read(json::nextString);
    }

    /**
     * Returns whether the next value is a text.
     *
     * @return whether it is a text
     */
    public boolean nextIsString() {
        return peek() == JsonToken.STRING;
    }

    /**
     * Reads one text, or a list of texts.
     *
     * @return the texts
     */
    public List<String> strings() {
        if (nextIsString()) return List.of(string());
        return list(JsonInput::string).decode(this);
    }

    /**
     * Reads true or false.
     *
     * @return the value
     */
    public boolean bool() {
        expect(JsonToken.BOOLEAN, "true or false");
        return read(json::nextBoolean);
    }

    /**
     * Reads an integer of up to 64 bits.
     *
     * @return the integer
     */
    public long integer() {
        expect(JsonToken.NUMBER, "an integer");
        try {
            return Long.parseLong(read(json::nextString));
        } catch (NumberFormatException e) {
            throw error("must be an integer of up to 64 bits");
        }
    }

    /**
     * Reads a date and time. The API leaves out the zone of some, which are in UTC.
     *
     * @return the time
     */
    public Instant instant() {
        String text = string();
        try {
            TemporalAccessor time =
                    DateTimeFormatter.ISO_DATE_TIME.parseBest(
                            text, OffsetDateTime::from, LocalDateTime::from);
            return time instanceof OffsetDateTime withZone
                    ? withZone.toInstant()
                    : LocalDateTime.from(time).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw error("must be a date and time");
        }
    }

    /**
     * Reads an object with any content. Its values are as {@link #value()} says.
     *
     * @return the object, which cannot be changed
     */
    public Map<String, @Nullable Object> object() {
        expect(JsonToken.BEGIN_OBJECT, "an object");
        return members(JsonInput::value);
    }

    /**
     * Reads any value: a text, a boolean, a {@link Long}, a {@link BigInteger}, a {@link
     * BigDecimal}, a list, a map or null.
     *
     * @return the value
     */
    public @Nullable Object value() {
        return switch (peek()) {
            case BEGIN_OBJECT -> object();
            case BEGIN_ARRAY -> items(JsonInput::value);
            case STRING -> string();
            case NUMBER -> number();
            case BOOLEAN -> bool();
            case NULL -> {
                skip();
                yield null;
            }
            default -> throw error("must be a value");
        };
    }

    /**
     * Returns a decoder of a list.
     *
     * @param <T> the type of an item
     * @param item reads an item
     * @return the decoder. Its lists cannot be changed.
     */
    public static <T> Decoder<List<T>> list(Decoder<T> item) {
        return in -> {
            in.expect(JsonToken.BEGIN_ARRAY, "a list");
            return in.items(item);
        };
    }

    /**
     * Returns a decoder of a map with texts as keys.
     *
     * @param <T> the type of a value
     * @param value reads a value
     * @return the decoder. Its maps keep the order, and cannot be changed.
     */
    public static <T> Decoder<Map<String, T>> map(Decoder<T> value) {
        return in -> {
            in.expect(JsonToken.BEGIN_OBJECT, "an object");
            return in.members(value);
        };
    }

    /**
     * Returns a decoder of a list, or of a page that has the list as its data.
     *
     * @param <T> the type of an item
     * @param item reads an item
     * @return the decoder
     */
    public static <T> Decoder<List<T>> listOrPage(Decoder<T> item) {
        return in -> page(item).decode(in).items();
    }

    /**
     * Returns a decoder of an object that gives the value of one field, which it must have.
     *
     * @param <T> the type of the value
     * @param model the name of the object, for the errors
     * @param field the name of the field
     * @param value reads the value
     * @return the decoder
     */
    public static <T> Decoder<T> field(String model, String field, Decoder<T> value) {
        return in -> {
            T read = null;
            in.beginObject(model);
            while (in.hasNext()) {
                if (in.nextName().equals(field)) {
                    read = in.read(value);
                } else {
                    in.skip();
                }
            }
            T found = in.required(field, read);
            in.endObject();
            return found;
        };
    }

    /**
     * Returns a decoder of an object that holds one list, which can be in a page too.
     *
     * @param <T> the type of an item
     * @param field the name of the list
     * @param item reads an item
     * @return the decoder
     */
    public static <T> Decoder<List<T>> listIn(String field, Decoder<T> item) {
        return field("List", field, listOrPage(item));
    }

    /**
     * Returns a decoder of a page. A list without a page around it is a page without counts.
     *
     * @param <T> the type of an item
     * @param item reads an item
     * @return the decoder
     */
    public static <T> Decoder<JsonPage<T>> page(Decoder<T> item) {
        return in -> {
            if (in.peek() != JsonToken.BEGIN_OBJECT) {
                return new JsonPage<>(list(item).decode(in), null, null);
            }
            List<T> data = null;
            Long totalCount = null;
            Long pageCount = null;
            in.beginObject("Page");
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "data" -> data = in.read(list(item));
                    case "total_count" -> totalCount = in.nullable(JsonInput::integer);
                    case "page_count" -> pageCount = in.nullable(JsonInput::integer);
                    default -> in.skip();
                }
            }
            JsonPage<T> page = new JsonPage<>(in.required("data", data), totalCount, pageCount);
            in.endObject();
            return page;
        };
    }

    private <T extends @Nullable Object> List<T> items(Decoder<T> item) {
        List<T> items = new ArrayList<>();
        read(() -> {
            json.beginArray();
            while (json.hasNext()) items.add(item.decode(this));
            json.endArray();
            return true;
        });
        return Collections.unmodifiableList(items);
    }

    private <T extends @Nullable Object> Map<String, T> members(Decoder<T> value) {
        Map<String, T> members = new LinkedHashMap<>();
        read(() -> {
            json.beginObject();
            while (json.hasNext()) {
                String name = json.nextName();
                if (members.containsKey(name)) throw error("has a name twice");
                members.put(name, value.decode(this));
            }
            json.endObject();
            return true;
        });
        return Collections.unmodifiableMap(members);
    }

    private Number number() {
        String text = read(json::nextString);
        if (text.length() > MAX_DIGITS) throw error("has a number with too many digits");
        if (text.chars().anyMatch(c -> c == '.' || c == 'e' || c == 'E')) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException e) {
                throw error("has a number with too large an exponent");
            }
        }
        BigInteger integer = new BigInteger(text);
        if (integer.bitLength() < Long.SIZE) return integer.longValue();
        return integer;
    }

    private JsonToken peek() {
        return read(json::peek);
    }

    private void expect(JsonToken token, String description) {
        if (peek() != token) throw error("must be " + description);
    }

    private <T extends @Nullable Object> T read(Read<T> read) {
        try {
            return read.run();
        } catch (IOException e) {
            // Gson quotes the names of the reply, which can hold what the caller sent.
            throw error("is not valid JSON");
        }
    }

    private JsonFormatException missing(String field) {
        fields.removeLast();
        fields.addLast(field);
        return error("is missing");
    }

    private JsonFormatException error(String problem) {
        if (models.isEmpty()) return new JsonFormatException("the reply " + problem);
        List<String> path = new ArrayList<>();
        var field = fields.iterator();
        for (String model : models) {
            String name = field.next();
            path.add(name.isEmpty() ? model : model + "." + name);
        }
        return new JsonFormatException(String.join(": ", path) + " " + problem);
    }
}
