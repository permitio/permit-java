package io.permit.client.internal;

import io.permit.client.internal.gson.Strictness;
import io.permit.client.internal.gson.stream.JsonReader;
import io.permit.client.internal.gson.stream.JsonToken;
import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What an error reply says, as the server wrote it. Clean each text before showing it.
 *
 * @param id the ID that Permit support can find the request by
 * @param title a short title
 * @param code the error code, such as {@code NOT_FOUND}
 * @param message what went wrong
 * @param fields the request fields that failed validation, or the reports on a condition set
 * @param additionalInfo any JSON value, as {@link JsonInput#value()} reads it, or null
 */
public record ErrorBody(
        @Nullable String id,
        @Nullable String title,
        @Nullable String code,
        @Nullable String message,
        List<Field> fields,
        @Nullable Object additionalInfo) {
    private static final ErrorBody EMPTY = new ErrorBody(null, null, null, null, List.of(), null);

    /**
     * A request field that failed validation.
     *
     * @param location where the field is, such as {@code body.email}
     * @param message why it failed
     * @param type the kind of failure
     */
    public record Field(String location, String message, @Nullable String type) {}

    /**
     * Reads the body of an error reply. A body that is not a JSON object, such as an HTML page from
     * a proxy, gives an empty result. So does a known field of another type.
     *
     * @param body the reply body
     * @return what the body says
     */
    public static ErrorBody parse(String body) {
        try (JsonReader json = new JsonReader(new StringReader(body))) {
            json.setStrictness(Strictness.STRICT);
            if (json.peek() != JsonToken.BEGIN_OBJECT) return EMPTY;
            return read(json, body);
        } catch (IOException | IllegalStateException e) {
            // The status alone still says what failed.
            return EMPTY;
        }
    }

    private static ErrorBody read(JsonReader json, String body) throws IOException {
        String id = null;
        String title = null;
        String code = null;
        String message = null;
        String detail = null;
        List<Field> fields = List.of();
        boolean hasInfo = false;
        json.beginObject();
        while (json.hasNext()) {
            switch (json.nextName()) {
                case "id" -> id = text(json);
                case "title" -> title = text(json);
                case "error_code" -> code = text(json);
                case "message" -> message = text(json);
                case "detail" -> {
                    if (json.peek() == JsonToken.BEGIN_ARRAY) {
                        fields = fields(json);
                    } else if (json.peek() == JsonToken.BEGIN_OBJECT) {
                        ErrorBody inner = inner(json);
                        detail = inner.message();
                        fields = inner.fields();
                    } else {
                        detail = text(json);
                    }
                }
                case "additional_info" -> {
                    hasInfo = true;
                    if (json.peek() == JsonToken.BEGIN_OBJECT) {
                        fields = inner(json).fields();
                    } else {
                        json.skipValue();
                    }
                }
                default -> json.skipValue();
            }
        }
        json.endObject();
        return new ErrorBody(
                id,
                title,
                code,
                message == null ? detail : message,
                fields,
                hasInfo ? additionalInfo(body) : null);
    }

    /** Reads the value by itself, so that one that is not valid does not lose the other fields. */
    private static @Nullable Object additionalInfo(String body) {
        try {
            return JsonInput.parse(body, ErrorBody::additionalInfo);
        } catch (JsonFormatException e) {
            return null;
        }
    }

    private static @Nullable Object additionalInfo(JsonInput in) {
        Object info = null;
        in.beginObject("Error");
        while (in.hasNext()) {
            if (in.nextName().equals("additional_info")) {
                info = in.value();
            } else {
                in.skip();
            }
        }
        in.endObject();
        return info;
    }

    /**
     * Reads a detail such as {@code {"error": "why"}} or {@code {"errors": {"error-0": ...}}}, or
     * additional info such as {@code {"reports": [...]}}.
     */
    private static ErrorBody inner(JsonReader json) throws IOException {
        String message = null;
        List<Field> fields = List.of();
        json.beginObject();
        while (json.hasNext()) {
            switch (json.nextName()) {
                case "error", "errors", "reports" -> {
                    if (json.peek() == JsonToken.BEGIN_OBJECT) {
                        fields = namedFields(json);
                    } else if (json.peek() == JsonToken.BEGIN_ARRAY) {
                        fields = fields(json);
                    } else {
                        message = text(json);
                    }
                }
                // "token" repeats a credential that the caller sent.
                default -> json.skipValue();
            }
        }
        json.endObject();
        return new ErrorBody(null, null, null, message, fields, null);
    }

    private static List<Field> fields(JsonReader json) throws IOException {
        List<Field> fields = new ArrayList<>();
        json.beginArray();
        while (json.hasNext()) addField(json, fields);
        json.endArray();
        return List.copyOf(fields);
    }

    private static List<Field> namedFields(JsonReader json) throws IOException {
        List<Field> fields = new ArrayList<>();
        json.beginObject();
        while (json.hasNext()) {
            if (json.nextName().startsWith("error-")) {
                addField(json, fields);
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        return List.copyOf(fields);
    }

    private static void addField(JsonReader json, List<Field> fields) throws IOException {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue();
            return;
        }
        String location = "";
        String message = null;
        String type = null;
        json.beginObject();
        while (json.hasNext()) {
            switch (json.nextName()) {
                case "loc", "location" -> location = location(json);
                case "msg", "message" -> message = text(json);
                case "reference" -> location = Objects.requireNonNullElse(text(json), "");
                case "type", "code" -> type = text(json);
                // "input" repeats what the caller sent, which can be a credential.
                default -> json.skipValue();
            }
        }
        json.endObject();
        if (message != null) fields.add(new Field(location, message, type));
    }

    private static String location(JsonReader json) throws IOException {
        if (json.peek() != JsonToken.BEGIN_ARRAY) {
            json.skipValue();
            return "";
        }
        List<String> parts = new ArrayList<>();
        json.beginArray();
        while (json.hasNext()) {
            if (json.peek() == JsonToken.NUMBER) {
                parts.add(json.nextString());
            } else {
                String part = text(json);
                if (part != null) parts.add(part);
            }
        }
        json.endArray();
        return String.join(".", parts);
    }

    private static @Nullable String text(JsonReader json) throws IOException {
        if (json.peek() == JsonToken.STRING) return json.nextString();
        json.skipValue();
        return null;
    }
}
