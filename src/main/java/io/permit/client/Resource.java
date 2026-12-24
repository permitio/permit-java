package io.permit.client;

import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The resource that a decision is about: one object, or a whole type. It cannot be changed: each
 * method that adds something returns another resource.
 *
 * <pre>{@code
 * Resource budget = Resource.of("document", "budget").inTenant("acme");
 * Resource anyDocument = Resource.of("document").inTenant("acme");
 * }</pre>
 */
public final class Resource {
    private final String type;
    private final @Nullable String key;
    private final @Nullable String tenant;
    private final Map<String, @Nullable Object> attributes;
    private final Map<String, @Nullable Object> context;

    private Resource(
            String type,
            @Nullable String key,
            @Nullable String tenant,
            Map<String, @Nullable Object> attributes,
            Map<String, @Nullable Object> context) {
        this.type = type;
        this.key = key;
        this.tenant = tenant;
        this.attributes = attributes;
        this.context = context;
    }

    /**
     * Returns a resource type, to ask about the type and not about one object. The roles that a
     * user has on one object do not count then.
     *
     * @param type the key of the type, such as {@code document}
     * @return the resource
     * @throws IllegalArgumentException if the type is blank, or holds a colon, which the key of a
     *     type cannot have. {@code document:budget} is {@code Resource.of("document", "budget")}.
     */
    public static Resource of(String type) {
        return new Resource(Arguments.resourceType(type), null, null, Map.of(), Map.of());
    }

    /**
     * Returns one object.
     *
     * @param type the key of the type, such as {@code document}
     * @param key the key of the object, which is sent unchanged
     * @return the resource
     * @throws IllegalArgumentException if the type or the key is blank, or the type holds a colon
     */
    public static Resource of(String type, String key) {
        String checked = Arguments.notBlank("resource key", key);
        return new Resource(Arguments.resourceType(type), checked, null, Map.of(), Map.of());
    }

    /**
     * Returns this resource in a tenant. A resource without a tenant is in the default tenant of
     * the client, or is refused after {@link Permit.Builder#noDefaultTenant}.
     *
     * <p>The PDP counts the roles that the user has in this tenant, and does not compare it with
     * the tenant of the stored object. Take the key from your own data, not from the request.
     *
     * @param value the key of the tenant
     * @return the new resource
     * @throws IllegalArgumentException if the key is blank
     */
    public Resource inTenant(String value) {
        String checked = Arguments.notBlank("tenant", value);
        return new Resource(type, key, checked, attributes, context);
    }

    /**
     * Returns this resource with one more attribute, for attribute-based rules.
     *
     * <p>In the PDP container, the attribute wins over the stored one of the same name, for this
     * decision only. If both are maps, they are merged: a name that the new map leaves out keeps
     * its stored value.
     *
     * @param name the name of the attribute. An attribute that has the name is replaced.
     * @param value a text, number, boolean, list, map or null. Send an ID of more than 18 digits as
     *     text, and not as a number.
     * @return the new resource
     * @throws IllegalArgumentException if JSON has no form for the value
     */
    public Resource withAttribute(String name, @Nullable Object value) {
        Map<String, @Nullable Object> added = new LinkedHashMap<>(attributes);
        added.put(Objects.requireNonNull(name, "name"), value);
        return withAttributes(added);
    }

    /**
     * Returns this resource with other attributes, in place of those that were added to it. The PDP
     * still reads the stored attributes that the call does not send.
     *
     * @param values the attributes, whose values are as {@link #withAttribute} says
     * @return the new resource
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public Resource withAttributes(Map<String, ? extends @Nullable Object> values) {
        Map<String, @Nullable Object> copy =
                JsonValues.copyWithAnyNumber("resource attributes", values);
        return new Resource(type, key, tenant, copy, context);
    }

    /**
     * Returns this resource with a context of its own, which only your own policy code can read.
     * The conditions of user sets and resource sets read neither this context nor that of the call.
     *
     * @param values the context, whose values are as {@link #withAttribute} says. The client adds
     *     the tenant as {@code tenant}, unless the context has that name or the call is {@link
     *     Permit#checkInAllTenants}.
     * @return the new resource
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public Resource withContext(Map<String, ? extends @Nullable Object> values) {
        Map<String, @Nullable Object> copy =
                JsonValues.copyWithAnyNumber("resource context", values);
        return new Resource(type, key, tenant, attributes, copy);
    }

    /**
     * Returns the key of the type.
     *
     * @return the key of the type
     */
    public String type() {
        return type;
    }

    /**
     * Returns the key of the object.
     *
     * @return the key, or null for a whole type
     */
    public @Nullable String key() {
        return key;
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
     * Returns the attributes.
     *
     * @return the attributes, which cannot be changed
     */
    public Map<String, @Nullable Object> attributes() {
        return attributes;
    }

    /**
     * Returns the context of the resource.
     *
     * @return the context, which cannot be changed
     */
    public Map<String, @Nullable Object> context() {
        return context;
    }

    /**
     * Returns the tenant to decide in.
     *
     * @param defaultTenant the tenant if the resource names none, or null if it has to name one
     */
    String tenantOr(@Nullable String defaultTenant) {
        if (tenant != null) return tenant;
        if (defaultTenant != null) return defaultTenant;
        throw new IllegalArgumentException(
                "The resource has no tenant, and the client has no default tenant. Name the tenant"
                        + " with inTenant(...)");
    }

    void write(JsonOutput out, @Nullable String defaultTenant) {
        String sentTenant = tenantOr(defaultTenant);
        Map<String, @Nullable Object> sentContext = new LinkedHashMap<>(context);
        if (!context.containsKey("tenant")) sentContext.put("tenant", sentTenant);
        write(out, sentTenant, sentContext);
    }

    /**
     * Writes the resource for a check in all tenants, without a copy of the tenant in its context.
     * The PDP puts each tenant in the tenant field only, so the copy would name another one. For
     * the same reason the resource needs no tenant here.
     */
    void writeForAllTenants(JsonOutput out, @Nullable String defaultTenant) {
        write(out, tenant == null ? defaultTenant : tenant, context);
    }

    private void write(
            JsonOutput out,
            @Nullable String sentTenant,
            Map<String, @Nullable Object> sentContext) {
        out.beginObject();
        out.field("type", type, JsonOutput::string);
        out.field("key", key, JsonOutput::string);
        out.field("tenant", sentTenant, JsonOutput::string);
        out.field("attributes", attributes.isEmpty() ? null : attributes, JsonOutput::object);
        out.field("context", sentContext.isEmpty() ? null : sentContext, JsonOutput::object);
        out.endObject();
    }

    private List<@Nullable Object> values() {
        return Arrays.asList(type, key, tenant, attributes, context);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof Resource that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the keys, for a log. The attributes and the context are not shown. */
    @Override
    public String toString() {
        return new ModelText("Resource")
                .add("type", type)
                .add("key", key)
                .add("tenant", tenant)
                .toString();
    }
}
