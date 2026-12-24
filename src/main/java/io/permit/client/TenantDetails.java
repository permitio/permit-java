package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** A tenant in a reply of the PDP. */
public final class TenantDetails {
    private final String key;
    private final Map<String, @Nullable Object> attributes;

    TenantDetails(JsonInput in) {
        String readKey = null;
        Map<String, @Nullable Object> readAttributes = null;
        in.beginObject("TenantDetails");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "key" -> readKey = in.read(JsonInput::string);
                case "attributes" -> readAttributes = in.nullable(JsonInput::object);
                default -> in.skip();
            }
        }
        key = in.required("key", readKey);
        attributes = readAttributes == null ? Map.of() : readAttributes;
        in.endObject();
    }

    /**
     * Returns the key.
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
        return List.of(key, attributes);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof TenantDetails that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the key, for a log. The attributes are not shown. */
    @Override
    public String toString() {
        return new ModelText("TenantDetails").add("key", key).toString();
    }
}
