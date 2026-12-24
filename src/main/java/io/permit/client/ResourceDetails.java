package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** An object of a resource type in a reply of the PDP. */
public final class ResourceDetails {
    private final String type;
    private final String key;
    private final Map<String, @Nullable Object> attributes;

    ResourceDetails(JsonInput in) {
        String readType = null;
        String readKey = null;
        Map<String, @Nullable Object> readAttributes = null;
        in.beginObject("ResourceDetails");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "type" -> readType = in.read(JsonInput::string);
                case "key" -> readKey = in.read(JsonInput::string);
                case "attributes" -> readAttributes = in.nullable(JsonInput::object);
                default -> in.skip();
            }
        }
        type = in.required("type", readType);
        key = in.required("key", readKey);
        attributes = readAttributes == null ? Map.of() : readAttributes;
        in.endObject();
    }

    /**
     * Returns the key of the type.
     *
     * @return the key of the type, such as {@code document}
     */
    public String type() {
        return type;
    }

    /**
     * Returns the key of the object.
     *
     * @return the key
     */
    public String key() {
        return key;
    }

    /**
     * Returns the attributes that the PDP knows.
     *
     * @return the attributes, which cannot be changed. The map is empty if the reply has none.
     */
    public Map<String, @Nullable Object> attributes() {
        return attributes;
    }

    private List<Object> values() {
        return List.of(type, key, attributes);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof ResourceDetails that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the type and the key, for a log. The attributes are not shown. */
    @Override
    public String toString() {
        return new ModelText("ResourceDetails").add("type", type).add("key", key).toString();
    }
}
