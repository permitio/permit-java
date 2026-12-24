package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A resource, in the words of AuthZEN: one object, or a whole type.
 *
 * <p>Name the tenant with {@link #inTenant}. The client does not add its default tenant here. For
 * an evaluation without a tenant, the PDP container ignores the roles that the subject has in a
 * tenant, and can ignore those on the object too. The cloud PDP decides in the tenant {@code
 * default}.
 *
 * <p>A resource that {@link AuthZenService#searchResources(AuthZenSubject, String, String)} finds
 * has no tenant. Name it before an evaluation.
 */
public final class AuthZenResource {
    /** AuthZEN has no field for the tenant, so the PDP reads it from this property. */
    private static final String TENANT = "tenant";

    private final String type;
    private final @Nullable String id;
    private final @Nullable String tenant;

    /** The properties without the tenant. */
    private final Map<String, @Nullable Object> properties;

    private AuthZenResource(
            String type,
            @Nullable String id,
            @Nullable String tenant,
            Map<String, @Nullable Object> properties) {
        this.type = type;
        this.id = id;
        this.tenant = tenant;
        this.properties = properties;
    }

    /** Reads a result of a search, which is always one object. */
    AuthZenResource(JsonInput in) {
        String readType = null;
        String readId = null;
        Map<String, @Nullable Object> readProperties = null;
        in.beginObject("AuthZenResource");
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
        tenant = null;
        properties = readProperties == null ? Map.of() : withoutTenant(readProperties);
        in.endObject();
    }

    /** An evaluation would take a stored attribute of this name for the tenant to decide in. */
    private static Map<String, @Nullable Object> withoutTenant(
            Map<String, @Nullable Object> attributes) {
        Map<String, @Nullable Object> others = new LinkedHashMap<>(attributes);
        others.remove(TENANT);
        return Collections.unmodifiableMap(others);
    }

    /**
     * Returns a resource type, to ask about the type and not about one object.
     *
     * @param type the key of the type, such as {@code document}
     * @return the resource
     * @throws IllegalArgumentException if the type is blank or holds a colon
     */
    public static AuthZenResource of(String type) {
        return new AuthZenResource(Arguments.resourceType(type), null, null, Map.of());
    }

    /**
     * Returns one object.
     *
     * @param type the key of the type, such as {@code document}
     * @param id the key of the object, which is sent unchanged
     * @return the resource
     * @throws IllegalArgumentException if the type or the ID is blank, or the type holds a colon
     */
    public static AuthZenResource of(String type, String id) {
        String checked = Arguments.notBlank("resource id", id);
        return new AuthZenResource(Arguments.resourceType(type), checked, null, Map.of());
    }

    /**
     * Returns this resource in a tenant. AuthZEN has no field for it, so the client sends it as the
     * property {@code tenant}.
     *
     * <p>The PDP counts the roles that the subject has in this tenant, and does not compare it with
     * the tenant of the stored object. Take the key from your own data, not from the request.
     *
     * @param value the key of the tenant
     * @return the new resource
     * @throws IllegalArgumentException if the key is blank
     */
    public AuthZenResource inTenant(String value) {
        return new AuthZenResource(type, id, Arguments.notBlank("tenant", value), properties);
    }

    /**
     * Returns this resource with other properties, in place of all that it has. The PDP reads them
     * as the attributes of the object. In the PDP container, they win over the stored attributes of
     * the same name, and two maps under one name are merged. The tenant stays as it is.
     *
     * <p>A property called {@code tenant} is refused, because the PDP would take it for the tenant.
     * If you pass stored attributes, such as {@link ResourceDetails#attributes}, leave out one of
     * that name.
     *
     * @param values the properties: texts, numbers, booleans, lists, maps and null
     * @return the new resource
     * @throws IllegalArgumentException if JSON has no form for a value, or a property is called
     *     {@code tenant}. Use {@link #inTenant} for the tenant.
     */
    public AuthZenResource withProperties(Map<String, ? extends @Nullable Object> values) {
        Map<String, @Nullable Object> copy =
                JsonValues.copyWithAnyNumber("resource properties", values);
        if (copy.containsKey(TENANT)) {
            throw new IllegalArgumentException(
                    "Leave out the property tenant, and name the tenant with inTenant(...)");
        }
        return new AuthZenResource(type, id, tenant, copy);
    }

    /**
     * Returns the key of the type.
     *
     * @return the type
     */
    public String type() {
        return type;
    }

    /**
     * Returns the key of the object.
     *
     * @return the ID, or null for a whole type
     */
    public @Nullable String id() {
        return id;
    }

    /**
     * Returns the key of the tenant.
     *
     * @return the key, or null if the resource names no tenant
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the properties without the tenant, which {@link #tenant} returns. Those of a found
     * resource are the stored attributes of the object, without one that is called {@code tenant}.
     *
     * @return the properties, which cannot be changed
     */
    public Map<String, @Nullable Object> properties() {
        return properties;
    }

    void write(JsonOutput out) {
        Map<String, @Nullable Object> sent = new LinkedHashMap<>();
        if (tenant != null) sent.put(TENANT, tenant);
        sent.putAll(properties);
        out.beginObject();
        out.field("type", type, JsonOutput::string);
        out.field("id", id, JsonOutput::string);
        out.field("properties", sent.isEmpty() ? null : sent, JsonOutput::object);
        out.endObject();
    }

    private List<@Nullable Object> values() {
        return Arrays.asList(type, id, tenant, properties);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthZenResource that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the type, the ID and the tenant, for a log. The properties are not shown. */
    @Override
    public String toString() {
        return new ModelText("AuthZenResource")
                .add("type", type)
                .add("id", id)
                .add("tenant", tenant)
                .toString();
    }
}
