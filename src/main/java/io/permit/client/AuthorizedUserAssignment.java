package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** Why a user of {@link AuthorizedUsers} may do the action: a role, or an attribute-based rule. */
public final class AuthorizedUserAssignment {
    private final String user;
    private final String tenant;
    private final String resource;
    private final String role;

    AuthorizedUserAssignment(JsonInput in) {
        String readUser = null;
        String readTenant = null;
        String readResource = null;
        String readRole = null;
        in.beginObject("AuthorizedUserAssignment");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "user" -> readUser = in.read(JsonInput::string);
                case "tenant" -> readTenant = in.read(JsonInput::string);
                case "resource" -> readResource = in.read(JsonInput::string);
                case "role" -> readRole = in.read(JsonInput::string);
                default -> in.skip();
            }
        }
        user = in.required("user", readUser);
        tenant = in.required("tenant", readTenant);
        resource = in.required("resource", readResource);
        role = in.required("role", readRole);
        in.endObject();
    }

    /**
     * Returns the key of the user.
     *
     * @return the key
     */
    public String user() {
        return user;
    }

    /**
     * Returns the key of the tenant that the call asked about.
     *
     * @return the key
     */
    public String tenant() {
        return tenant;
    }

    /**
     * Returns what the role is assigned on.
     *
     * @return an object such as {@code document:budget}, or a tenant such as {@code __tenant:acme}.
     *     For an attribute-based rule, it is the key of the resource set.
     */
    public String resource() {
        return resource;
    }

    /**
     * Returns the role.
     *
     * @return the role on an object, such as {@code document#editor}, or in a tenant, such as
     *     {@code editor}. The cloud PDP writes the second as {@code __tenant#editor}. For an
     *     attribute-based rule, it is the key of the user set.
     */
    public String role() {
        return role;
    }

    private List<String> values() {
        return List.of(user, tenant, resource, role);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthorizedUserAssignment that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    @Override
    public String toString() {
        return new ModelText("AuthorizedUserAssignment")
                .add("user", user)
                .add("tenant", tenant)
                .add("resource", resource)
                .add("role", role)
                .toString();
    }
}
