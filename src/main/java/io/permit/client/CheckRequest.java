package io.permit.client;

import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One check of a bulk check: may this user do this action on this resource? */
public final class CheckRequest {
    private final User user;
    private final String action;
    private final Resource resource;
    private final Map<String, @Nullable Object> context;

    private CheckRequest(
            User user, String action, Resource resource, Map<String, @Nullable Object> context) {
        this.user = user;
        this.action = action;
        this.resource = resource;
        this.context = context;
    }

    /**
     * Returns a check.
     *
     * @param user the user
     * @param action the key of the action, such as {@code read}
     * @param resource the resource
     * @return the check
     * @throws IllegalArgumentException if the action is blank
     */
    public static CheckRequest of(User user, String action, Resource resource) {
        return new CheckRequest(
                Objects.requireNonNull(user, "user"),
                Arguments.notBlank("action", action),
                Objects.requireNonNull(resource, "resource"),
                Map.of());
    }

    /**
     * Returns this check with a context, which the policy can read. It is merged with the context
     * of the client.
     *
     * @param values the context: texts, numbers, booleans, lists, maps and null. Send a long ID as
     *     text, as {@link User#withAttribute} says.
     * @return the new check
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public CheckRequest withContext(Map<String, ? extends @Nullable Object> values) {
        return new CheckRequest(
                user, action, resource, JsonValues.copyWithAnyNumber("context", values));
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
     * Returns the key of the action.
     *
     * @return the action
     */
    public String action() {
        return action;
    }

    /**
     * Returns the resource.
     *
     * @return the resource
     */
    public Resource resource() {
        return resource;
    }

    /**
     * Returns the context of this check.
     *
     * @return the context, which cannot be changed
     */
    public Map<String, @Nullable Object> context() {
        return context;
    }

    private List<Object> values() {
        return List.of(user, action, resource, context);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof CheckRequest that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the keys, for a log. The context is not shown. */
    @Override
    public String toString() {
        return new ModelText("CheckRequest")
                .add("user", user)
                .add("action", action)
                .add("resource", resource)
                .toString();
    }
}
