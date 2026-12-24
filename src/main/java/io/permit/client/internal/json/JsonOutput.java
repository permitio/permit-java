package io.permit.client.internal.json;

import io.permit.client.internal.gson.stream.JsonWriter;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Writes the body of a request. */
public final class JsonOutput {
    private final StringWriter text = new StringWriter();
    private final JsonWriter json = new JsonWriter(text);

    private JsonOutput() {
        json.setSerializeNulls(true);
    }

    /**
     * Writes one value.
     *
     * @param <T> the type of the value
     */
    @FunctionalInterface
    public interface Encoder<T> {
        /**
         * Writes a value.
         *
         * @param out the output
         * @param value the value
         */
        void encode(JsonOutput out, T value);
    }

    private interface Write {
        void run() throws IOException;
    }

    /**
     * Returns a value as JSON.
     *
     * @param <T> the type of the value
     * @param value the value
     * @param encoder writes the value
     * @return the JSON text
     * @throws IllegalArgumentException if a text has half of a surrogate pair, which UTF-8 would
     *     replace with a question mark
     */
    public static <T> String write(T value, Encoder<T> encoder) {
        JsonOutput out = new JsonOutput();
        encoder.encode(out, value);
        String body = out.text.toString();
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(body)) {
            throw new IllegalArgumentException("The request holds text that is not valid Unicode");
        }
        return body;
    }

    /** Opens an object. */
    public void beginObject() {
        write(json::beginObject);
    }

    /** Closes an object. */
    public void endObject() {
        write(json::endObject);
    }

    /**
     * Writes a field, or nothing if it has no value.
     *
     * @param <T> the type of the value
     * @param name the name of the field
     * @param value the value, or null to leave the field out
     * @param encoder writes the value
     */
    public <T> void field(String name, @Nullable T value, Encoder<T> encoder) {
        field(name, value, false, encoder);
    }

    /**
     * Writes a field that the API lets a caller clear.
     *
     * @param <T> the type of the value
     * @param name the name of the field
     * @param value the value, or null if there is none
     * @param clear whether to write null, and not to leave the field out, if there is no value
     * @param encoder writes the value
     */
    public <T> void field(String name, @Nullable T value, boolean clear, Encoder<T> encoder) {
        if (value != null) {
            write(() -> json.name(name));
            encoder.encode(this, value);
        } else if (clear) {
            write(() -> json.name(name).nullValue());
        }
    }

    /**
     * Writes a text.
     *
     * @param value the text
     */
    public void string(String value) {
        write(() -> json.value(value));
    }

    /**
     * Writes true or false.
     *
     * @param value the value
     */
    public void bool(boolean value) {
        write(() -> json.value(value));
    }

    /**
     * Writes an integer.
     *
     * @param value the integer
     */
    public void integer(long value) {
        write(() -> json.value(value));
    }

    /**
     * Writes an object with any content.
     *
     * @param value a copy that {@link JsonValues} made
     */
    public void object(Map<String, ? extends @Nullable Object> value) {
        value(value);
    }

    /**
     * Returns an encoder of a list.
     *
     * @param <T> the type of an item
     * @param item writes an item
     * @return the encoder
     */
    public static <T> Encoder<List<T>> list(Encoder<T> item) {
        return (out, items) -> {
            write(out.json::beginArray);
            for (T each : items) item.encode(out, each);
            write(out.json::endArray);
        };
    }

    /**
     * Returns an encoder of a map with texts as keys.
     *
     * @param <T> the type of a value
     * @param value writes a value
     * @return the encoder
     */
    public static <T> Encoder<Map<String, T>> map(Encoder<T> value) {
        return (out, members) -> {
            out.beginObject();
            members.forEach((name, member) -> out.field(name, member, value));
            out.endObject();
        };
    }

    private void value(@Nullable Object value) {
        if (value instanceof Map<?, ?> members) {
            beginObject();
            members.forEach((name, member) -> {
                write(() -> json.name(String.valueOf(name)));
                value(member);
            });
            endObject();
        } else if (value instanceof List<?> items) {
            write(json::beginArray);
            items.forEach(this::value);
            write(json::endArray);
        } else if (value instanceof Number number) {
            write(() -> json.value(number));
        } else if (value instanceof Boolean bool) {
            bool(bool);
        } else if (value == null) {
            write(json::nullValue);
        } else {
            string(value.toString());
        }
    }

    private static void write(Write write) {
        try {
            write.run();
        } catch (IOException e) {
            throw new UncheckedIOException("A string cannot fail to be written.", e);
        }
    }
}
