package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One operation of a spec.
 *
 * @param route the method and the path, as the spec writes them
 * @param id the operationId
 * @param stage "deprecated" when the spec says so, else "early-access" when its summary or a tag
 *     says EAP, else "ga"
 * @param definition the operation as the spec has it
 */
record Operation(String route, String id, String stage, JsonObject definition) {
    private static final Set<String> METHODS =
            Set.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

    /** Marks a path that takes any method. A correction may use it; OpenAPI has no such key. */
    private static final String ANY_METHOD = "x-any-method";

    static List<Operation> of(JsonObject spec) {
        List<Operation> operations = new ArrayList<>();
        for (Map.Entry<String, JsonElement> path : spec.getAsJsonObject("paths").entrySet()) {
            for (Map.Entry<String, JsonElement> item :
                    path.getValue().getAsJsonObject().entrySet()) {
                String key = item.getKey();
                if (!METHODS.contains(key) && !key.equals(ANY_METHOD)) {
                    continue;
                }
                String method = key.equals(ANY_METHOD) ? "ANY" : key.toUpperCase();
                JsonObject operation = item.getValue().getAsJsonObject();
                String route = method + " " + path.getKey();
                operations.add(
                        new Operation(
                                route,
                                Json.text(operation, "operationId"),
                                stage(operation),
                                operation));
            }
        }
        return operations;
    }

    private static String stage(JsonObject operation) {
        JsonElement deprecated = operation.get("deprecated");
        if (deprecated != null && deprecated.getAsBoolean()) {
            return "deprecated";
        }
        String summary = Json.text(operation, "summary");
        if (summary != null && isEarlyAccess(summary)) {
            return "early-access";
        }
        if (operation.has("tags")) {
            for (JsonElement tag : operation.getAsJsonArray("tags")) {
                if (isEarlyAccess(tag.getAsString())) {
                    return "early-access";
                }
            }
        }
        return "ga";
    }

    private static boolean isEarlyAccess(String text) {
        return text.matches(".*\\bEAP\\b.*");
    }
}
