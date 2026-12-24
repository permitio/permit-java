package io.permit.client.live;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Checks request bodies against the pinned spec, and shapes replies like it. */
final class SpecSchemas {
    private final JsonObject schemas;

    SpecSchemas(JsonObject spec) {
        this.schemas = spec.getAsJsonObject("components").getAsJsonObject("schemas");
    }

    JsonObject resolve(JsonObject schema) {
        if (!schema.has("$ref")) return schema;
        String ref = schema.get("$ref").getAsString();
        return resolve(schemas.getAsJsonObject(ref.substring(ref.lastIndexOf('/') + 1)));
    }

    /** Returns what is wrong with a request body, or null. */
    String problem(JsonObject unresolved, JsonElement value, String at) {
        JsonObject schema = resolve(unresolved);
        if (schema.has("anyOf")) {
            String last = null;
            for (JsonElement variant : schema.getAsJsonArray("anyOf")) {
                last = problem(variant.getAsJsonObject(), value, at);
                if (last == null) return null;
            }
            return last;
        }
        if (!hasTypeOf(schema, value)) return at + " is not of the type in the spec";
        if (value.isJsonObject()) return problemOfObject(schema, value.getAsJsonObject(), at);
        if (value.isJsonArray() && schema.has("items")) {
            for (JsonElement item : value.getAsJsonArray()) {
                String problem = problem(schema.getAsJsonObject("items"), item, at + "[]");
                if (problem != null) return problem;
            }
        }
        if (schema.has("enum") && !schema.getAsJsonArray("enum").contains(value)) {
            return at + " is not one of " + schema.get("enum");
        }
        if (schema.has("pattern")
                && !Pattern.compile(schema.get("pattern").getAsString())
                        .matcher(value.getAsString())
                        .find()) {
            return at + " does not match " + schema.get("pattern");
        }
        return null;
    }

    private String problemOfObject(JsonObject schema, JsonObject value, String at) {
        JsonObject properties = properties(schema);
        if (schema.has("required")) {
            for (JsonElement name : schema.getAsJsonArray("required")) {
                if (!value.has(name.getAsString())) return at + "." + name + " is missing";
            }
        }
        for (Map.Entry<String, JsonElement> field : value.entrySet()) {
            JsonObject known = properties.getAsJsonObject(field.getKey());
            if (known == null) known = additional(schema);
            if (known == null) return at + "." + field.getKey() + " is not in the spec";
            String problem = problem(known, field.getValue(), at + "." + field.getKey());
            if (problem != null) return problem;
        }
        return null;
    }

    /**
     * Returns the value in the shape of a reply: without the fields that the spec does not have,
     * and with a sample for each required field that the value lacks.
     */
    JsonElement fill(JsonObject unresolved, JsonElement value, String name) {
        JsonObject schema = resolve(unresolved);
        if (schema.has("anyOf")) return fill(variantFor(schema, value), value, name);
        if (value != null && value.isJsonNull()) return value;
        return switch (type(schema)) {
            case "object" -> fillObject(schema, value);
            case "array" -> {
                JsonArray filled = new JsonArray();
                if (value != null) {
                    for (JsonElement item : value.getAsJsonArray()) {
                        filled.add(fill(schema.getAsJsonObject("items"), item, name));
                    }
                }
                yield filled;
            }
            default -> value != null ? value : sample(schema, name);
        };
    }

    private JsonObject fillObject(JsonObject schema, JsonElement value) {
        JsonObject given = new JsonObject();
        if (value != null && value.isJsonPrimitive()) {
            // A request names an object by its key where the reply holds the object.
            given.add("key", value);
            given.add("name", value);
        } else if (value != null) {
            given = value.getAsJsonObject();
        }
        JsonObject filled = new JsonObject();
        JsonObject properties = properties(schema);
        for (String property : properties.keySet()) {
            boolean required =
                    schema.has("required")
                            && schema.getAsJsonArray("required")
                                    .contains(new JsonPrimitive(property));
            if (given.has(property) || required) {
                JsonObject known = properties.getAsJsonObject(property);
                filled.add(property, fill(known, given.get(property), property));
            }
        }
        JsonObject additional = additional(schema);
        if (additional != null) {
            for (Map.Entry<String, JsonElement> field : given.entrySet()) {
                if (properties.has(field.getKey())) continue;
                filled.add(field.getKey(), fill(additional, field.getValue(), field.getKey()));
            }
        }
        return filled;
    }

    /** Returns a new ID as the API writes it, without dashes. */
    static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static JsonElement sample(JsonObject schema, String name) {
        if (schema.has("enum")) return schema.getAsJsonArray("enum").get(0);
        return switch (type(schema)) {
            case "integer", "number" -> new JsonPrimitive(0);
            case "boolean" -> new JsonPrimitive(false);
            case "string" -> {
                String format = schema.has("format") ? schema.get("format").getAsString() : "";
                yield new JsonPrimitive(
                        switch (format) {
                            case "uuid" -> newId();
                            case "date-time" -> "2026-01-01T00:00:00+00:00";
                            default -> name;
                        });
            }
            default -> JsonNull.INSTANCE;
        };
    }

    private JsonObject variantFor(JsonObject schema, JsonElement value) {
        JsonObject first = null;
        for (JsonElement element : schema.getAsJsonArray("anyOf")) {
            JsonObject variant = resolve(element.getAsJsonObject());
            if (value != null && hasTypeOf(variant, value)) return variant;
            if (first == null && !type(variant).equals("null")) first = variant;
        }
        return first;
    }

    private static boolean hasTypeOf(JsonObject schema, JsonElement value) {
        String type = type(schema);
        if (type.isEmpty()) return true;
        if (value.isJsonNull()) return type.equals("null");
        if (value.isJsonObject()) return type.equals("object");
        if (value.isJsonArray()) return type.equals("array");
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return type.equals("boolean");
        if (primitive.isNumber()) return type.equals("integer") || type.equals("number");
        return type.equals("string");
    }

    private static String type(JsonObject schema) {
        if (schema.has("type")) return schema.get("type").getAsString();
        return schema.has("properties") ? "object" : "";
    }

    private static JsonObject properties(JsonObject schema) {
        return schema.has("properties") ? schema.getAsJsonObject("properties") : new JsonObject();
    }

    /** Returns the schema of the fields that have no name in the spec, or null if none may be. */
    private static JsonObject additional(JsonObject schema) {
        JsonElement additional = schema.get("additionalProperties");
        if (additional == null) return schema.has("properties") ? null : new JsonObject();
        if (additional.isJsonObject()) return additional.getAsJsonObject();
        return additional.getAsBoolean() ? new JsonObject() : null;
    }
}
