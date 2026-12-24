package io.permit.client;

import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Which permissions of a user to list. Without a filter, the PDP lists all of them.
 *
 * <pre>{@code
 * UserPermissionsQuery.of(user)
 *         .withTenants(List.of("acme"))
 *         .withResourceTypes(List.of("document", "__tenant"));
 * }</pre>
 */
public final class UserPermissionsQuery {
    private final User user;
    private final @Nullable List<String> tenants;
    private final @Nullable List<String> resources;
    private final @Nullable List<String> resourceTypes;
    private final Map<String, @Nullable Object> context;

    private UserPermissionsQuery(
            User user,
            @Nullable List<String> tenants,
            @Nullable List<String> resources,
            @Nullable List<String> resourceTypes,
            Map<String, @Nullable Object> context) {
        this.user = user;
        this.tenants = tenants;
        this.resources = resources;
        this.resourceTypes = resourceTypes;
        this.context = context;
    }

    /**
     * Returns a query for all permissions of a user.
     *
     * @param user the user
     * @return the query
     */
    public static UserPermissionsQuery of(User user) {
        Objects.requireNonNull(user, "user");
        return new UserPermissionsQuery(user, null, null, null, Map.of());
    }

    /**
     * Returns this query for some tenants only.
     *
     * <p>The filter narrows the result, and is not a permission check. Before you use an entry for
     * one tenant, compare the key of its tenant, {@link ObjectPermissions#tenant}, with the key of
     * that tenant.
     *
     * @param keys the keys of the tenants
     * @return the new query
     * @throws IllegalArgumentException if there is no key, or one is blank
     */
    public UserPermissionsQuery withTenants(List<String> keys) {
        List<String> copy = Arguments.keys("tenants", keys);
        return new UserPermissionsQuery(user, copy, resources, resourceTypes, context);
    }

    /**
     * Returns this query for some objects only. What a role in a tenant allows is listed under the
     * tenant, and not under each object.
     *
     * @param keys the objects, each with its type, such as {@code document:budget}. A tenant is an
     *     object of the type {@code __tenant}, such as {@code __tenant:acme}. For the objects in
     *     some tenants, use {@link #withTenants}.
     * @return the new query
     * @throws IllegalArgumentException if there is no object, or one is blank
     */
    public UserPermissionsQuery withResources(List<String> keys) {
        List<String> copy = Arguments.keys("resources", keys);
        return new UserPermissionsQuery(user, tenants, copy, resourceTypes, context);
    }

    /**
     * Returns this query for some resource types only. What the roles of the user in a tenant allow
     * is listed under the tenant, whose type is {@code __tenant}. Without this type, the result
     * leaves it out, also for objects of the other types.
     *
     * @param keys the keys of the types, such as {@code document} and {@code __tenant}
     * @return the new query
     * @throws IllegalArgumentException if there is no type, or one is blank
     */
    public UserPermissionsQuery withResourceTypes(List<String> keys) {
        List<String> copy = Arguments.keys("resourceTypes", keys);
        return new UserPermissionsQuery(user, tenants, resources, copy, context);
    }

    /**
     * Returns this query with a context, which the policy can read. It is merged with the context
     * of the client.
     *
     * @param values the context: texts, numbers, booleans, lists, maps and null. Send a long ID as
     *     text, as {@link User#withAttribute} says.
     * @return the new query
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public UserPermissionsQuery withContext(Map<String, ? extends @Nullable Object> values) {
        Map<String, @Nullable Object> copy = JsonValues.copyWithAnyNumber("context", values);
        return new UserPermissionsQuery(user, tenants, resources, resourceTypes, copy);
    }

    /**
     * Returns the user.
     *
     * @return the user
     */
    public User user() {
        return user;
    }

    /**
     * Returns the keys of the tenants.
     *
     * @return the keys, or null for every tenant
     */
    public @Nullable List<String> tenants() {
        return tenants;
    }

    /**
     * Returns the objects.
     *
     * @return the objects, or null for every object
     */
    public @Nullable List<String> resources() {
        return resources;
    }

    /**
     * Returns the keys of the resource types.
     *
     * @return the keys, or null for every type
     */
    public @Nullable List<String> resourceTypes() {
        return resourceTypes;
    }

    /**
     * Returns the context of this query.
     *
     * @return the context, which cannot be changed
     */
    public Map<String, @Nullable Object> context() {
        return context;
    }

    private List<@Nullable Object> values() {
        return Arrays.asList(user, tenants, resources, resourceTypes, context);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof UserPermissionsQuery that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the user and the filters, for a log. The context is not shown. */
    @Override
    public String toString() {
        return new ModelText("UserPermissionsQuery")
                .add("user", user)
                .add("tenants", tenants)
                .add("resources", resources)
                .add("resourceTypes", resourceTypes)
                .toString();
    }
}
