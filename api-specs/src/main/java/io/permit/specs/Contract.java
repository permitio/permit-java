package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** What a caller of an operation relies on: the form of its reply and what it must send. */
final class Contract {
    private static final String JSON = "application/json";
    private static final String NONE = "none";
    private static final String ONE = "one";
    private static final String LIST = "list";
    private static final String PAGE = "page";

    private final Set<String> replies = new TreeSet<>();
    private final Set<String> required = new TreeSet<>();

    /** Adds what one spec says about the operation. Both PDPs can serve the same one. */
    void add(JsonObject definition, JsonObject spec) {
        if (definition.has("responses")) {
            for (Map.Entry<String, JsonElement> reply :
                    definition.getAsJsonObject("responses").entrySet()) {
                if (reply.getKey().startsWith("2")) {
                    addReply(reply.getValue().getAsJsonObject().getAsJsonObject("content"), spec);
                }
            }
        }
        if (definition.has("parameters")) {
            for (JsonElement element : definition.getAsJsonArray("parameters")) {
                JsonObject parameter = element.getAsJsonObject();
                String in = Json.text(parameter, "in");
                // The route shows the parameters of the path.
                if ("true".equals(Json.text(parameter, "required")) && !"path".equals(in)) {
                    required.add(in + " " + Json.text(parameter, "name"));
                }
            }
        }
    }

    /**
     * Returns none, one, list or page, or null where the specs leave it open.
     *
     * <p>It is none when any successful reply has no body, because a caller cannot count on one. It
     * is page for a list or a page, because the client reads both in the same way. Any other mix is
     * no form that a row can have, so the text names its parts.
     */
    String reply() {
        if (replies.contains(NONE)) {
            return NONE;
        }
        if (replies.equals(Set.of(LIST, PAGE))) {
            return PAGE;
        }
        return replies.isEmpty() ? null : String.join(" or ", replies);
    }

    /** Returns the required parameters outside the path, or null if there are none. */
    String requires() {
        return required.isEmpty() ? null : String.join(", ", required);
    }

    private void addReply(JsonObject content, JsonObject spec) {
        if (content == null) {
            replies.add(NONE);
        } else if (content.has(JSON)) {
            addForm(content.getAsJsonObject(JSON).getAsJsonObject("schema"), spec);
        } else {
            replies.addAll(content.keySet());
        }
    }

    private void addForm(JsonObject schema, JsonObject spec) {
        if (schema.has("anyOf")) {
            schema.getAsJsonArray("anyOf").forEach(form -> addForm(form.getAsJsonObject(), spec));
        } else if (schema.has("$ref")) {
            for (String name : Schemas.references(schema)) {
                addForm(Schemas.all(spec).getAsJsonObject(name), spec);
            }
        } else if (!Schemas.isAny(schema)) {
            replies.add(form(schema));
        }
    }

    private static String form(JsonObject schema) {
        String type = Json.text(schema, "type");
        if ("array".equals(type)) {
            return LIST;
        }
        if ("null".equals(type)) {
            return type;
        }
        JsonObject properties = schema.getAsJsonObject("properties");
        boolean page =
                properties != null
                        && properties.has("data")
                        && properties.has("total_count")
                        && properties.has("page_count");
        return page ? PAGE : ONE;
    }
}
