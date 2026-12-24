package io.permit.specs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.function.Supplier;

/**
 * A Java type, and the code that reads, writes and copies its values.
 *
 * @param name the type as Java writes it, such as {@code List<UserRole>}
 * @param primitive the type for a value that is always there, such as {@code long}
 * @param parameter the type that a builder takes
 * @param decoder an expression for a JsonInput.Decoder
 * @param encoder an expression for a JsonOutput.Encoder
 * @param copy an expression that copies the value %s, or null when the value cannot change
 * @param sample a JSON value of the type, for the tests of the models
 */
record JavaType(
        String name,
        String primitive,
        String parameter,
        String decoder,
        String encoder,
        String copy,
        Supplier<JsonElement> sample) {

    /** The start of the code that copies an object with any content. */
    private static final String COPY_ANY = "JsonValues.copy(\"";

    /** Returns a type that a method of JsonInput reads and one of JsonOutput writes. */
    static JavaType basic(String name, String primitive, String method, String sample) {
        return new JavaType(
                name,
                primitive,
                primitive,
                "JsonInput::" + method,
                "JsonOutput::" + method,
                null,
                () -> JsonParser.parseString(sample));
    }

    static JavaType text(String sample) {
        return basic("String", "String", "string", "\"" + sample + "\"");
    }

    /** Returns an object with any content, for the field that errors name. */
    static JavaType anyObject(String field) {
        return new JavaType(
                "Map<String, @Nullable Object>",
                "Map<String, @Nullable Object>",
                "Map<String, ? extends @Nullable Object>",
                "JsonInput::object",
                "JsonOutput::object",
                COPY_ANY + field + "\", %s)",
                () -> JsonParser.parseString("{\"n\": 9007199254740993, \"none\": null}"));
    }

    /** Returns a class of the model package that reads and writes itself. */
    static JavaType model(String name, Supplier<JsonElement> sample) {
        return new JavaType(name, name, name, name + "::read", name + "::write", null, sample);
    }

    /** Whether a value has any content, also inside a list or a map. */
    boolean holdsAnyContent() {
        return copy != null && copy.contains(COPY_ANY);
    }

    JavaType list() {
        return list("JsonInput.list(" + decoder + ")");
    }

    JavaType list(String listDecoder) {
        String type = "List<" + name + ">";
        return new JavaType(
                type,
                type,
                type,
                listDecoder,
                "JsonOutput.list(" + encoder + ")",
                copyOfItems(),
                () -> {
                    JsonArray array = new JsonArray();
                    array.add(sample.get());
                    return array;
                });
    }

    JavaType map() {
        String type = "Map<String, " + name + ">";
        return new JavaType(
                type,
                type,
                type,
                "JsonInput.map(" + decoder + ")",
                "JsonOutput.map(" + encoder + ")",
                copyOfItems(),
                () -> {
                    JsonObject object = new JsonObject();
                    object.add("a_key", sample.get());
                    return object;
                });
    }

    /** Copies a list or a map, and each item too if it can change. */
    private String copyOfItems() {
        String item = copy == null ? "" : ", item -> " + copy.replace("%s", "item");
        return "JsonValues.copy(%s" + item + ")";
    }
}
