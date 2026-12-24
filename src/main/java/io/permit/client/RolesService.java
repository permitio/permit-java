package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleCreateBulk;
import io.permit.client.model.RoleCreateBulkOperationResult;
import io.permit.client.model.RoleRead;
import io.permit.client.model.RoleUpdate;

import java.util.List;

/**
 * The tenant roles of an environment. A user has such a role in a tenant, and it can grant
 * permissions on every resource. For the roles of one resource, see {@link ResourceRolesService}.
 *
 * <p>Get this service from {@link Permit#roles()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/RolesExample.java">RolesExample</a>
 */
public final class RolesService {
    private static final Route LIST =
            new Route("list_roles", "GET", "/v2/schema/{proj_id}/{env_id}/roles");
    private static final Route GET =
            new Route("get_role", "GET", "/v2/schema/{proj_id}/{env_id}/roles/{role_id}");
    private static final Route CREATE =
            new Route("create_role", "POST", "/v2/schema/{proj_id}/{env_id}/roles");
    private static final Route UPDATE =
            new Route("update_role", "PATCH", "/v2/schema/{proj_id}/{env_id}/roles/{role_id}");
    private static final Route DELETE =
            new Route("delete_role", "DELETE", "/v2/schema/{proj_id}/{env_id}/roles/{role_id}");
    private static final Route ANCESTORS =
            new Route(
                    "get_role_ancestors",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/roles/{role_id}/ancestors");
    private static final Route DESCENDANTS =
            new Route(
                    "get_role_descendants",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/roles/{role_id}/descendants");
    private static final Route ASSIGN_PERMISSIONS =
            new Route(
                    "assign_permissions_to_role",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/roles/{role_id}/permissions");
    private static final Route REMOVE_PERMISSIONS =
            new Route(
                    "remove_permissions_from_role",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/roles/{role_id}/permissions");
    private static final Route BULK_REPLACE =
            new Route(
                    "bulk_create_or_replace_roles",
                    "PUT",
                    "/v2/schema/{proj_id}/{env_id}/bulk/roles");

    private final Caller api;

    RolesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the roles.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RoleRead> list(RoleListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Reads the first page of the roles, as {@link #list(RoleListOptions)} does with the default
     * options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RoleRead> list() {
        return list(RoleListOptions.builder().build());
    }

    /**
     * Returns all roles that match. Only reading them sends requests.
     *
     * <p>The API sorts them by the time of creation, which is the same for all roles of one {@link
     * #bulkReplace}. If these fill more than one page, a loop can miss a role or give it twice,
     * also when nothing changes. Before you act on a role that is missing, ask for it with {@link
     * #get}.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the roles
     */
    public Paged<RoleRead> all(RoleListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Returns all roles, as {@link #all(RoleListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the roles
     */
    public Paged<RoleRead> all() {
        return all(RoleListOptions.builder().build());
    }

    /**
     * Reads a role.
     *
     * @param role the key or ID of the role
     * @return the role
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role
     * @throws PermitException if the call fails
     */
    public RoleRead get(String role) {
        return api.call(Call.inScope(GET, role), ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Creates a role.
     *
     * @param role the role to create
     * @return the role as the API stored it
     * @throws ConflictException if there is already a tenant role, a user set or a resource with
     *     this key
     * @throws NotFoundException if the role names a permission or a role that does not exist
     * @throws PermitException if the call fails
     */
    public RoleRead create(RoleCreate role) {
        String body = JsonOutput.write(role, ModelAccess.codecs().encodeRoleCreate());
        return api.call(Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Changes a role. Fields that the update leaves out stay as they are, and each field that it
     * has replaces the whole old value, except for {@code grantedTo}, see {@link
     * io.permit.client.model.DerivedRoleBlockEdit}. To add or remove single permissions, use {@link
     * #assignPermissions} and {@link #removePermissions}.
     *
     * @param role the key or ID of the role
     * @param update the changes
     * @return the role after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role, or the update names a permission or a
     *     role that does not exist
     * @throws PermitException if the call fails
     */
    public RoleRead update(String role, RoleUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeRoleUpdate());
        return api.call(
                Call.inScope(UPDATE, role).withBody(body), ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Deletes a role with everything that belongs to it: its permissions, its assignments to users
     * and its condition set rules. The roles that extend it stay, without the permissions that they
     * had from it.
     *
     * @param role the key or ID of the role
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String role) {
        api.run(Call.inScope(DELETE, role));
    }

    /**
     * Reads the roles that a role extends, those that they extend, and so on.
     *
     * @param role the key or ID of the role
     * @return the roles
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role
     * @throws PermitException if the call fails
     */
    public List<RoleRead> ancestors(String role) {
        return api.call(
                Call.inScope(ANCESTORS, role),
                JsonInput.listIn("roles", ModelAccess.codecs().decodeRoleRead()));
    }

    /**
     * Reads the roles that extend a role, those that extend them, and so on.
     *
     * @param role the key or ID of the role
     * @return the roles
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role
     * @throws PermitException if the call fails
     */
    public List<RoleRead> descendants(String role) {
        return api.call(
                Call.inScope(DESCENDANTS, role),
                JsonInput.listIn("roles", ModelAccess.codecs().decodeRoleRead()));
    }

    /**
     * Adds permissions to a role, which keeps those that it has.
     *
     * @param role the key or ID of the role
     * @param permissions the permissions, each an action or an action group with its resource, such
     *     as {@code document:read}
     * @return the role after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role or permission
     * @throws PermitException if the call fails
     */
    public RoleRead assignPermissions(String role, List<String> permissions) {
        String body =
                JsonOutput.write(permissions, ModelAccess.codecs().encodeAddRolePermissions());
        return api.call(
                Call.inScope(ASSIGN_PERMISSIONS, role).withBody(body),
                ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Removes permissions from a role. Permissions that the role does not have are skipped.
     *
     * @param role the key or ID of the role
     * @param permissions the permissions, each an action or an action group with its resource, such
     *     as {@code document:read}
     * @return the role after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such role
     * @throws PermitException if the call fails
     */
    public RoleRead removePermissions(String role, List<String> permissions) {
        String body =
                JsonOutput.write(permissions, ModelAccess.codecs().encodeRemoveRolePermissions());
        return api.call(
                Call.inScope(REMOVE_PERMISSIONS, role).withBody(body),
                ModelAccess.codecs().decodeRoleRead());
    }

    /**
     * Creates each role that does not exist, and replaces each one that does. The list can hold
     * tenant roles and roles of resources. Other roles stay as they are. If the call fails with an
     * error of the API, it changes nothing.
     *
     * <p>This is not an {@link #update}. A role that exists loses its description, its attributes
     * and its permissions for single actions if the new definition leaves them out. It keeps the
     * roles that it extends, its derivations and its action groups. To change the settings of a
     * derivation that the role already has, use an update of the role and not this call, as {@link
     * io.permit.client.model.DerivedRoleBlockEdit} says.
     *
     * <p>The client sends the request again after a server error or a lost reply. The roles that an
     * earlier request created are then in {@code updated()}, not in {@code created()}.
     *
     * @param roles the roles, at least one and at most 1000, and each role only once
     * @return the keys of the roles that the call created and of those that it replaced, in no
     *     particular order. The key of a role of a resource has the form {@code document#editor}.
     * @throws NotFoundException if a role names a resource, an action or a role that does not exist
     * @throws PermitException if the call fails
     */
    public RoleCreateBulkOperationResult bulkReplace(List<RoleCreateBulk> roles) {
        String body = JsonOutput.write(roles, ModelAccess.codecs().encodeRoleCreateBulkOperation());
        return api.call(
                Call.inScope(BULK_REPLACE).withBody(body),
                ModelAccess.codecs().decodeRoleCreateBulkOperationResult());
    }
}
