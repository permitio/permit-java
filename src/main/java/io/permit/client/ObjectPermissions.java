package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/** What a user may do in one tenant, or on one object of a resource type. */
public final class ObjectPermissions {
    private static final JsonInput.Decoder<List<String>> TEXTS = JsonInput.list(JsonInput::string);

    private final @Nullable TenantDetails tenant;
    private final @Nullable ResourceDetails resource;
    private final List<String> permissions;
    private final List<String> roles;

    ObjectPermissions(JsonInput in) {
        TenantDetails readTenant = null;
        ResourceDetails readResource = null;
        List<String> readPermissions = null;
        List<String> readRoles = null;
        in.beginObject("ObjectPermissions");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "tenant" -> readTenant = in.nullable(TenantDetails::new);
                case "resource" -> readResource = in.nullable(ResourceDetails::new);
                case "permissions" -> readPermissions = in.read(TEXTS);
                case "roles" -> readRoles = in.nullable(TEXTS);
                default -> in.skip();
            }
        }
        tenant = readTenant;
        resource = readResource;
        permissions = in.required("permissions", readPermissions);
        roles = readRoles == null ? List.of() : readRoles;
        in.endObject();
    }

    /**
     * Returns the tenant, or the tenant of the object.
     *
     * @return the tenant, or null if the reply does not name it
     */
    public @Nullable TenantDetails tenant() {
        return tenant;
    }

    /**
     * Returns the object.
     *
     * @return the object, or null for the permissions in a tenant. It can also be null for an
     *     object on which only attribute-based rules allow something.
     */
    public @Nullable ResourceDetails resource() {
        return resource;
    }

    /**
     * Returns the permissions.
     *
     * @return the permissions, each with its resource type, such as {@code document:read}
     */
    public List<String> permissions() {
        return permissions;
    }

    /**
     * Returns the roles of the user in the tenant or on the object.
     *
     * @return the keys of the roles, or an empty list if the reply has none. The cloud PDP can
     *     write a tenant role as {@code __tenant#viewer}.
     */
    public List<String> roles() {
        return roles;
    }

    private List<@Nullable Object> values() {
        return Arrays.asList(tenant, resource, permissions, roles);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof ObjectPermissions that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    @Override
    public String toString() {
        return new ModelText("ObjectPermissions")
                .add("tenant", tenant)
                .add("resource", resource)
                .add("permissions", permissions)
                .add("roles", roles)
                .toString();
    }
}
