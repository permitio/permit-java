package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Puts one schema in place of others that have the same fields, so that they share its class. The
 * rows of models.json with {@code same} name them.
 */
final class SharedClasses {
    private SharedClasses() {}

    /** Returns the spec without the schemas that share the class of another one. */
    static JsonObject apply(JsonObject spec, JsonObject registry, ModelRules rules) {
        JsonObject result = spec.deepCopy();
        for (Map.Entry<String, JsonObject> row : rules.shared().entrySet()) {
            String schema = row.getKey();
            String of = Json.text(row.getValue(), "of");
            JsonObject schemas = Schemas.all(result);
            // The rules report a row that nothing uses.
            if (!schemas.has(schema) || !schemas.has(of)) continue;
            rules.model(schema);
            Set<String> added = new TreeSet<>();
            if (row.getValue().has("adds")) {
                row.getValue().getAsJsonArray("adds").forEach(f -> added.add(f.getAsString()));
            }
            JsonObject source = schemas.getAsJsonObject(schema);
            Set<String> other = differences(source, schemas.getAsJsonObject(of), added);
            if (!other.isEmpty()) {
                rules.problem(
                        schema
                                + " and "
                                + of
                                + " differ in "
                                + other
                                + ". Give "
                                + schema
                                + " a class of its own in models.json, or correct its adds.");
                continue;
            }
            for (String field : added) {
                JsonObject definition =
                        source.getAsJsonObject("properties").getAsJsonObject(field).deepCopy();
                definition.addProperty("description", onlyReturnedBy(schema, spec, registry));
                // The default would hide that the call does not return the field.
                definition.remove("default");
                schemas.getAsJsonObject(of).getAsJsonObject("properties").add(field, definition);
            }
            result = Json.parse(result.toString().replace(reference(schema), reference(of)));
        }
        return result;
    }

    /** Returns the fields that are not the same, apart from those that only the first one has. */
    private static Set<String> differences(JsonObject first, JsonObject second, Set<String> added) {
        Map<String, JsonElement> left = fields(first).asMap();
        Map<String, JsonElement> right = fields(second).asMap();
        Set<String> names = new TreeSet<>(left.keySet());
        names.addAll(right.keySet());
        names.addAll(added);
        names.removeIf(name ->
                added.contains(name)
                        ? left.containsKey(name) && !right.containsKey(name)
                        : left.containsKey(name) && left.get(name).equals(right.get(name)));
        if (!Objects.equals(first.get("enum"), second.get("enum"))) names.add("enum");
        return names;
    }

    /** Returns what the class depends on: each field with its type, and whether it is required. */
    private static JsonObject fields(JsonObject schema) {
        Set<String> required = new HashSet<>();
        if (schema.has("required")) {
            schema.getAsJsonArray("required").forEach(name -> required.add(name.getAsString()));
        }
        JsonObject fields = Schemas.shownProperties(schema).deepCopy();
        for (Map.Entry<String, JsonElement> field : fields.entrySet()) {
            JsonObject definition = field.getValue().getAsJsonObject();
            definition.remove("title");
            definition.remove("description");
            definition.addProperty("required", required.contains(field.getKey()));
        }
        return fields;
    }

    private static String onlyReturnedBy(String schema, JsonObject spec, JsonObject registry) {
        TreeSet<String> methods = new TreeSet<>();
        Map<String, JsonObject> rows = OperationRegistry.rowsByRoute(registry);
        for (Operation operation : Operation.of(spec)) {
            JsonElement replies = operation.definition().get("responses");
            if (!Schemas.references(replies).contains(schema)) continue;
            String method = ModelPlan.javaMethod(rows.get(operation.route()));
            if (method == null) continue;
            methods.add("`" + method + "`");
            if (method.endsWith(".list(...)")) {
                methods.add("`" + method.replace(".list(", ".all(") + "`");
            }
        }
        String last = methods.pollLast();
        if (methods.isEmpty()) return "Only " + last + " returns it.";
        return "Only " + String.join(", ", methods) + " and " + last + " return it.";
    }

    private static String reference(String schema) {
        return "\"#/components/schemas/" + schema + "\"";
    }
}
