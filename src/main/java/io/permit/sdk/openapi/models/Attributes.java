package io.permit.sdk.openapi.models;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.ToNumberPolicy;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Arbitrary resource attributes that will be used to enforce attribute-based access control
 * policies. Unlike the generated models, this one is written by hand.
 */
@JsonAdapter(Attributes.Adapter.class)
public class Attributes {
    private final transient Map<String, Object> additionalProperties = new LinkedHashMap<>();

    /** Returns the attributes by name. Changes to the map change this object. */
    public Map<String, Object> getAdditionalProperties() {
        return additionalProperties;
    }

    public void setAdditionalProperty(String name, Object value) {
        additionalProperties.put(name, value);
    }

    public Attributes withAdditionalProperty(String name, Object value) {
        additionalProperties.put(name, value);
        return this;
    }

    static class Adapter extends TypeAdapter<Attributes> {
        private static final Gson GSON =
                new GsonBuilder()
                        .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
                        .create();

        @Override
        public void write(JsonWriter out, Attributes value) throws IOException {
            JsonObject json = new JsonObject();
            // A subclass may declare attributes as fields, which Gson reads by reflection.
            if (value.getClass() != Attributes.class) {
                JsonElement fields = GSON.toJsonTree(value);
                if (fields.isJsonObject()) {
                    json = fields.getAsJsonObject();
                }
            }
            JsonObject properties = GSON.toJsonTree(value.additionalProperties).getAsJsonObject();
            for (Map.Entry<String, JsonElement> property : properties.entrySet()) {
                json.add(property.getKey(), property.getValue());
            }
            GSON.toJson(json, out);
        }

        @Override
        public Attributes read(JsonReader in) throws IOException {
            Attributes attributes = new Attributes();
            Map<String, Object> properties =
                    GSON.fromJson(in, new TypeToken<Map<String, Object>>() {}.getType());
            attributes.additionalProperties.putAll(properties);
            return attributes;
        }
    }
}
