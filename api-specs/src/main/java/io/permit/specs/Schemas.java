package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Finds the schemas that operations use, and reads what a schema says about a property. */
final class Schemas {
    private static final String REFERENCE = "#/components/schemas/";

    private static final Set<String> FORMS =
            Set.of("type", "$ref", "anyOf", "oneOf", "allOf", "not", "enum", "const");

    private Schemas() {}

    /** Returns every schema that the request bodies of the routes hold, at any depth. */
    static Set<String> ofRequests(JsonObject spec, Set<String> routes) {
        Set<String> names = new TreeSet<>();
        for (Operation operation : Operation.of(spec)) {
            if (routes.contains(operation.route())) {
                collect(operation.definition().get("requestBody"), all(spec), names);
            }
        }
        return names;
    }

    static JsonObject all(JsonObject spec) {
        return spec.getAsJsonObject("components").getAsJsonObject("schemas");
    }

    /** Returns the properties of a schema that the API's documentation shows. */
    static JsonObject shownProperties(JsonObject schema) {
        JsonObject shown = new JsonObject();
        if (schema.has("properties")) {
            for (Map.Entry<String, JsonElement> property :
                    schema.getAsJsonObject("properties").entrySet()) {
                if (!property.getValue().getAsJsonObject().has("hidden_from_schema")) {
                    shown.add(property.getKey(), property.getValue());
                }
            }
        }
        return shown;
    }

    /** Returns whether a property can have any value, because nothing says what it is. */
    static boolean isAny(JsonObject property) {
        return FORMS.stream().noneMatch(property::has);
    }

    static boolean isNullable(JsonObject property) {
        if (property.has("anyOf")) {
            for (JsonElement form : property.getAsJsonArray("anyOf")) {
                if ("null".equals(Json.text(form.getAsJsonObject(), "type"))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the form of a value in short: a type or the name of a schema, {@code [string]} for a
     * list, {@code {string}} for a map, {@code password} for what the spec marks as one, {@code
     * any}, or several with {@code |} between them. A form that it does not know is the text of the
     * definition.
     */
    static String form(JsonObject definition) {
        if (definition.has("anyOf")) {
            List<String> forms = new ArrayList<>();
            definition.getAsJsonArray("anyOf").forEach(f -> forms.add(form(f.getAsJsonObject())));
            return String.join(" | ", forms);
        }
        if (definition.has("$ref")) return String.join("", references(definition));
        if (isAny(definition)) return "any";
        String type = Json.text(definition, "type");
        if (definition.has("oneOf") || definition.has("allOf") || definition.has("properties")) {
            return definition.toString();
        }
        if ("array".equals(type) && definition.has("items")) {
            return "[" + form(definition.getAsJsonObject("items")) + "]";
        }
        if ("object".equals(type)) return "{" + String.join(" | ", values(definition)) + "}";
        if (type == null) return definition.toString();
        return isPassword(definition) ? "password" : type;
    }

    /** Returns the forms of the values in a map. */
    private static Set<String> values(JsonObject definition) {
        Set<String> values = new TreeSet<>();
        if (definition.has("patternProperties")) {
            for (JsonElement value :
                    definition.getAsJsonObject("patternProperties").asMap().values()) {
                values.add(form(value.getAsJsonObject()));
            }
        }
        JsonElement others = definition.get("additionalProperties");
        if (others != null && others.isJsonObject()) {
            values.add(form(others.getAsJsonObject()));
        } else if (values.isEmpty() || (others != null && others.getAsBoolean())) {
            values.add("any");
        }
        return values;
    }

    /** Returns whether the spec marks a value, or one in it, as a password. */
    static boolean isPassword(JsonElement definition) {
        if (definition.isJsonArray()) {
            for (JsonElement item : definition.getAsJsonArray()) {
                if (isPassword(item)) return true;
            }
        }
        if (!definition.isJsonObject()) return false;
        JsonObject object = definition.getAsJsonObject();
        return new JsonPrimitive("password").equals(object.get("format"))
                || new JsonPrimitive(true).equals(object.get("writeOnly"))
                || object.asMap().values().stream().anyMatch(Schemas::isPassword);
    }

    /** Returns the schemas that a part of a spec names itself, and not those that they name. */
    static Set<String> references(JsonElement json) {
        Set<String> names = new TreeSet<>();
        if (json == null) {
            return names;
        }
        if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(item -> names.addAll(references(item)));
        } else if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> member : json.getAsJsonObject().entrySet()) {
                if (member.getKey().equals("$ref")) {
                    names.add(member.getValue().getAsString().substring(REFERENCE.length()));
                } else {
                    names.addAll(references(member.getValue()));
                }
            }
        }
        return names;
    }

    private static void collect(JsonElement json, JsonObject schemas, Set<String> names) {
        for (String name : references(json)) {
            if (names.add(name)) {
                collect(schemas.get(name), schemas, names);
            }
        }
    }
}
