package io.permit.specs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Applies the reviewed corrections of corrections.json to specs in memory.
 *
 * <p>A change names a place by JSON pointer. With "expect" and "value" it replaces, with "expect"
 * alone it removes, and with "value" alone it adds. It applies only when the spec holds exactly the
 * expected value, or nothing for an addition, so a correction that upstream has made is reported.
 */
final class Corrections {
    private static final Set<String> CORRECTION_KEYS =
            Set.of("id", "spec", "ticket", "reason", "changes");
    private static final Set<String> CHANGE_KEYS = Set.of("path", "expect", "value");

    private Corrections() {}

    static List<String> apply(JsonObject document, Map<String, JsonObject> specs) {
        List<String> problems = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement element : document.getAsJsonArray("corrections")) {
            JsonObject correction = element.getAsJsonObject();
            String name = "Correction " + Json.text(correction, "id");
            if (!correction.keySet().equals(CORRECTION_KEYS)) {
                problems.add(name + " must have exactly the keys " + sorted(CORRECTION_KEYS) + ".");
                continue;
            }
            if (!ids.add(Json.text(correction, "id"))) {
                problems.add(name + " is listed twice.");
            }
            if (Json.text(correction, "reason").isBlank()
                    || !Json.text(correction, "ticket").matches("PER-\\d+")) {
                problems.add(name + " needs a reason and a PER ticket.");
            }
            JsonObject spec = specs.get(Json.text(correction, "spec"));
            if (spec == null) {
                problems.add(name + " names no pinned spec: " + Json.text(correction, "spec"));
                continue;
            }
            for (JsonElement change : correction.getAsJsonArray("changes")) {
                String problem = apply(change.getAsJsonObject(), spec);
                if (problem != null) {
                    problems.add(name + ": " + problem);
                }
            }
        }
        return problems;
    }

    static Set<String> ids(JsonObject document) {
        Set<String> ids = new HashSet<>();
        for (JsonElement correction : document.getAsJsonArray("corrections")) {
            ids.add(Json.text(correction.getAsJsonObject(), "id"));
        }
        return ids;
    }

    /** Applies one change and returns null, or returns why it does not apply. */
    private static String apply(JsonObject change, JsonObject spec) {
        String pointer = Json.text(change, "path");
        JsonElement expect = change.get("expect");
        JsonElement value = change.get("value");
        if (pointer == null
                || !pointer.startsWith("/")
                || !CHANGE_KEYS.containsAll(change.keySet())
                || (expect == null && value == null)) {
            return "a change needs a path, and expect, value or both: " + change;
        }
        int split = pointer.lastIndexOf('/');
        JsonElement parent = spec;
        if (split > 0) {
            for (String token : pointer.substring(1, split).split("/", -1)) {
                parent = child(parent, unescape(token));
            }
        }
        String key = unescape(pointer.substring(split + 1));
        JsonElement current = child(parent, key);
        if (expect == null && current != null) {
            return "is stale. The spec now has " + pointer + ".";
        }
        if (expect != null && !expect.equals(current)) {
            return "is stale. The spec no longer has the expected value at " + pointer + ".";
        }
        if (parent instanceof JsonObject object) {
            if (value == null) {
                object.remove(key);
            } else {
                object.add(key, value.deepCopy());
            }
            return null;
        }
        if (parent instanceof JsonArray array && current != null) {
            int index = Integer.parseInt(key);
            if (value == null) {
                array.remove(index);
            } else {
                array.set(index, value.deepCopy());
            }
            return null;
        }
        return "there is no object to change at " + pointer + ".";
    }

    private static JsonElement child(JsonElement parent, String key) {
        if (parent instanceof JsonObject object) {
            return object.get(key);
        }
        if (parent instanceof JsonArray array && key.matches("\\d{1,9}")) {
            int index = Integer.parseInt(key);
            return index < array.size() ? array.get(index) : null;
        }
        return null;
    }

    private static String unescape(String token) {
        return token.replace("~1", "/").replace("~0", "~");
    }

    private static List<String> sorted(Set<String> keys) {
        return keys.stream().sorted().toList();
    }
}
