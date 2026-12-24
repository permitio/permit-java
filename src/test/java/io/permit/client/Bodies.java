package io.permit.client;

import io.permit.client.internal.json.JsonInput;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** Reads the bodies that a test server got. */
final class Bodies {
    private Bodies() {}

    static Map<String, @Nullable Object> object(String body) {
        return JsonInput.parse(body, JsonInput::object);
    }

    /** Returns the context of one check of a bulk check. */
    static Map<String, @Nullable Object> contextOf(String body, int index) {
        List<Map<String, @Nullable Object>> checks =
                JsonInput.parse(body, JsonInput.list(JsonInput.map(JsonInput::value)));
        @SuppressWarnings("unchecked")
        Map<String, @Nullable Object> context =
                (Map<String, @Nullable Object>) checks.get(index).get("context");
        return context;
    }
}
