package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Who acts, in the words of AuthZEN. For Permit it is a user, and its ID is the key of the user.
 */
public final class AuthZenSubject {
    private final String type;
    private final String id;
    private final Map<String, @Nullable Object> properties;

    private AuthZenSubject(String type, String id, Map<String, @Nullable Object> properties) {
        this.type = type;
        this.id = id;
        this.properties = properties;
    }

    AuthZenSubject(JsonInput in) {
        String readType = null;
        String readId = null;
        Map<String, @Nullable Object> readProperties = null;
        in.beginObject("AuthZenSubject");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "type" -> readType = in.read(JsonInput::string);
                case "id" -> readId = in.read(JsonInput::string);
                case "properties" -> readProperties = in.nullable(JsonInput::object);
                default -> in.skip();
            }
        }
        type = in.required("type", readType);
        id = in.required("id", readId);
        properties = readProperties == null ? Map.of() : readProperties;
        in.endObject();
    }

    /**
     * Returns a subject.
     *
     * @param type the type, such as {@code user}
     * @param id the key of the user, which is sent unchanged
     * @return the subject
     * @throws IllegalArgumentException if the type or the ID is blank
     */
    public static AuthZenSubject of(String type, String id) {
        return new AuthZenSubject(
                Arguments.notBlank("subject type", type),
                Arguments.notBlank("subject id", id),
                Map.of());
    }

    /**
     * Returns this subject with other properties, in place of all that it has. The PDP reads {@code
     * first_name}, {@code last_name} and {@code email} as those of the user, and the others as the
     * attributes of the user. Only your own policy code can read these three. To change the email
     * that attribute-based rules read, update the user in Permit.
     *
     * <p>In the PDP container, the attributes win over the stored ones of the same name, and two
     * maps under one name are merged.
     *
     * @param values the properties: texts, numbers, booleans, lists, maps and null
     * @return the new subject
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public AuthZenSubject withProperties(Map<String, ? extends @Nullable Object> values) {
        return new AuthZenSubject(
                type, id, JsonValues.copyWithAnyNumber("subject properties", values));
    }

    /**
     * Returns the type.
     *
     * @return the type
     */
    public String type() {
        return type;
    }

    /**
     * Returns the ID.
     *
     * @return the ID
     */
    public String id() {
        return id;
    }

    /**
     * Returns the properties.
     *
     * @return the properties, which cannot be changed
     */
    public Map<String, @Nullable Object> properties() {
        return properties;
    }

    void write(JsonOutput out) {
        out.beginObject();
        out.field("type", type, JsonOutput::string);
        out.field("id", id, JsonOutput::string);
        out.field("properties", properties.isEmpty() ? null : properties, JsonOutput::object);
        out.endObject();
    }

    private List<Object> values() {
        return List.of(type, id, properties);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthZenSubject that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the type and the ID, for a log. The properties are not shown. */
    @Override
    public String toString() {
        return new ModelText("AuthZenSubject").add("type", type).add("id", id).toString();
    }
}
