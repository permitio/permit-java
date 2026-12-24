package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The users who may do an action on a resource. */
public final class AuthorizedUsers {
    private static final JsonInput.Decoder<Map<String, List<AuthorizedUserAssignment>>> USERS =
            JsonInput.map(JsonInput.list(AuthorizedUserAssignment::new));

    private final String resource;
    private final String tenant;
    private final Map<String, List<AuthorizedUserAssignment>> users;

    AuthorizedUsers(JsonInput in) {
        String readResource = null;
        String readTenant = null;
        Map<String, List<AuthorizedUserAssignment>> readUsers = null;
        in.beginObject("AuthorizedUsers");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "resource" -> readResource = in.read(JsonInput::string);
                case "tenant" -> readTenant = in.read(JsonInput::string);
                case "users" -> readUsers = in.read(USERS);
                default -> in.skip();
            }
        }
        resource = in.required("resource", readResource);
        tenant = in.required("tenant", readTenant);
        Map<String, List<AuthorizedUserAssignment>> allowed = new LinkedHashMap<>();
        in.required("users", readUsers)
                .forEach((user, assignments) -> {
                    // Nothing allows a user who has no assignment.
                    if (!assignments.isEmpty()) allowed.put(user, assignments);
                });
        users = Collections.unmodifiableMap(allowed);
        in.endObject();
    }

    /**
     * Returns the resource that the PDP decided about.
     *
     * @return an object such as {@code document:budget}, or a type such as {@code document:*}
     */
    public String resource() {
        return resource;
    }

    /**
     * Returns the tenant that the PDP decided about.
     *
     * @return the key of the tenant
     */
    public String tenant() {
        return tenant;
    }

    /**
     * Returns the users.
     *
     * @return what allows each user, by the key of the user. It is empty if the PDP finds nobody,
     *     and cannot be changed.
     */
    public Map<String, List<AuthorizedUserAssignment>> users() {
        return users;
    }

    private List<Object> values() {
        return List.of(resource, tenant, users);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthorizedUsers that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    @Override
    public String toString() {
        return new ModelText("AuthorizedUsers")
                .add("resource", resource)
                .add("tenant", tenant)
                .add("users", users)
                .toString();
    }
}
