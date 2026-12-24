package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/** A role assignment that the PDP container holds. */
public final class LocalRoleAssignment {
    private final String user;
    private final String role;
    private final String tenant;
    private final @Nullable String resourceInstance;

    LocalRoleAssignment(JsonInput in) {
        String readUser = null;
        String readRole = null;
        String readTenant = null;
        String readInstance = null;
        in.beginObject("LocalRoleAssignment");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "user" -> readUser = in.read(JsonInput::string);
                case "role" -> readRole = in.read(JsonInput::string);
                case "tenant" -> readTenant = in.read(JsonInput::string);
                case "resource_instance" -> readInstance = in.nullable(JsonInput::string);
                default -> in.skip();
            }
        }
        user = in.required("user", readUser);
        role = in.required("role", readRole);
        tenant = in.required("tenant", readTenant);
        resourceInstance = readInstance;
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
     * Returns the key of the role.
     *
     * @return the key
     */
    public String role() {
        return role;
    }

    /**
     * Returns the key of the tenant.
     *
     * @return the key
     */
    public String tenant() {
        return tenant;
    }

    /**
     * Returns the object that the role is assigned on.
     *
     * @return the object, such as {@code document:budget}, or null for a role in the tenant
     */
    public @Nullable String resourceInstance() {
        return resourceInstance;
    }

    private List<@Nullable String> values() {
        return Arrays.asList(user, role, tenant, resourceInstance);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof LocalRoleAssignment that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    @Override
    public String toString() {
        return new ModelText("LocalRoleAssignment")
                .add("user", user)
                .add("role", role)
                .add("tenant", tenant)
                .add("resourceInstance", resourceInstance)
                .toString();
    }
}
