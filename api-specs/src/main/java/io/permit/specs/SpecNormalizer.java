package io.permit.specs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Set;

/**
 * Gives a spec one form, so that a diff between two versions shows only what changed.
 *
 * <p>Keys are sorted. Examples are left out, because the API invents new IDs for them each time one
 * of its servers starts. Descriptions stay: the models take their documentation from them.
 */
final class SpecNormalizer {
    private static final Set<String> EXAMPLES = Set.of("example", "examples");
    // These hold application values, in which "example" is not a keyword.
    private static final Set<String> VALUES = Set.of("default", "enum", "const");
    // These map names to objects, so a name such as "example" in them is not a keyword.
    private static final Set<String> NAME_MAPS =
            Set.of(
                    "properties",
                    "patternProperties",
                    "$defs",
                    "schemas",
                    "paths",
                    "responses",
                    "content",
                    "headers",
                    "securitySchemes");

    private SpecNormalizer() {}

    static String normalize(JsonObject spec) {
        return Json.write(Json.sortKeys(withoutExamples(spec)));
    }

    private static JsonElement withoutExamples(JsonElement json) {
        if (json.isJsonArray()) {
            JsonArray kept = new JsonArray();
            json.getAsJsonArray().forEach(item -> kept.add(withoutExamples(item)));
            return kept;
        }
        if (!json.isJsonObject()) {
            return json;
        }
        JsonObject kept = new JsonObject();
        for (Map.Entry<String, JsonElement> member : json.getAsJsonObject().entrySet()) {
            String key = member.getKey();
            JsonElement value = member.getValue();
            if (EXAMPLES.contains(key)) {
                continue;
            }
            if (VALUES.contains(key)) {
                kept.add(key, value);
            } else if (NAME_MAPS.contains(key) && value.isJsonObject()) {
                JsonObject named = new JsonObject();
                value.getAsJsonObject()
                        .entrySet()
                        .forEach(e -> named.add(e.getKey(), withoutExamples(e.getValue())));
                kept.add(key, named);
            } else {
                kept.add(key, withoutExamples(value));
            }
        }
        return kept;
    }
}
