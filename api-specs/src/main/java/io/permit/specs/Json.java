package io.permit.specs;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeMap;

/** Strict JSON reading, and one fixed way to write it. */
final class Json {
    private static final Gson PRETTY =
            new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

    private Json() {}

    static JsonObject read(Path file) throws IOException {
        try {
            return parse(Files.readString(file));
        } catch (JsonParseException | IllegalStateException e) {
            throw new IllegalStateException(file + " is not a JSON object: " + e.getMessage(), e);
        }
    }

    static JsonObject parse(String text) {
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setStrictness(Strictness.STRICT);
        return JsonParser.parseReader(reader).getAsJsonObject();
    }

    /** Indents by two spaces, keeps numbers as written and ends with a newline. */
    static String write(JsonElement json) {
        return PRETTY.toJson(json) + "\n";
    }

    static JsonElement sortKeys(JsonElement json) {
        if (json.isJsonArray()) {
            JsonArray sorted = new JsonArray();
            json.getAsJsonArray().forEach(item -> sorted.add(sortKeys(item)));
            return sorted;
        }
        if (!json.isJsonObject()) {
            return json;
        }
        JsonObject sorted = new JsonObject();
        new TreeMap<>(json.getAsJsonObject().asMap())
                .forEach((key, value) -> sorted.add(key, sortKeys(value)));
        return sorted;
    }

    /** Returns the text of a member, or null when the object has no such member. */
    static String text(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value != null && value.isJsonArray()) return value.toString();
        return value == null ? null : value.getAsString();
    }

    static String sha256(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform must provide SHA-256.", e);
        }
    }
}
