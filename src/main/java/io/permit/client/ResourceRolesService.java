package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.DerivedRoleRuleCreate;
import io.permit.client.model.DerivedRoleRuleDelete;
import io.permit.client.model.DerivedRoleRuleRead;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.ResourceRoleRead;
import io.permit.client.model.ResourceRoleUpdate;
import io.permit.client.model.RoleDerivationSettings;

import java.util.List;

/**
 * The roles of a resource, and their derivations. A user has such a role on one instance of the
 * resource, such as {@code editor} on one document.
 *
 * <p>A role derivation gives the role to users who have another role on a related resource. For
 * example, the owner of a folder is an editor of each document in it.
 *
 * <p>Get this service from {@link Permit#resourceRoles()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceRolesExample.java">ResourceRolesExample</a>
 */
public final class ResourceRolesService {
    private static final Route LIST =
            new Route(
                    "list_resource_roles",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles");
    private static final Route GET =
            new Route(
                    "get_resource_role",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_role",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles");
    private static final Route UPDATE =
            new Route(
                    "update_resource_role",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource_role",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}");
    private static final Route ANCESTORS =
            new Route(
                    "get_resource_role_ancestors",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/ancestors");
    private static final Route DESCENDANTS =
            new Route(
                    "get_resource_role_descendants",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/descendants");
    private static final Route ASSIGN_PERMISSIONS =
            new Route(
                    "assign_permissions_to_resource_role",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/permissions");
    private static final Route REMOVE_PERMISSIONS =
            new Route(
                    "remove_permissions_from_resource_role",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/permissions");
    private static final Route CREATE_DERIVATION =
            new Route(
                    "create_implicit_grant",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/implicit_grants");
    private static final Route DELETE_DERIVATION =
            new Route(
                    "delete_implicit_grant",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/implicit_grants");
    private static final Route UPDATE_DERIVATION_CONDITIONS =
            new Route(
                    "update_implicit_grants_conditions",
                    "PUT",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/roles/{role_id}"
                            + "/implicit_grants/conditions");

    private final Caller api;

    ResourceRolesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the roles of a resource.
     *
     * @param resource the key or ID of the resource
     * @param options which page to read
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceRoleRead> list(String resource, ListOptions options) {
        return api.list(
                Call.inScope(LIST, resource),
                options,
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Reads the first page of the roles of a resource, as {@link #list(String, ListOptions)} does
     * with the default options.
     *
     * @param resource the key or ID of the resource
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceRoleRead> list(String resource) {
        return list(resource, ListOptions.DEFAULT);
    }

    /**
     * Returns all roles of a resource. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @param options the page to start at, and the size of a page
     * @return the roles
     */
    public Paged<ResourceRoleRead> all(String resource, ListOptions options) {
        return api.all(
                Call.inScope(LIST, resource),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Returns all roles of a resource, as {@link #all(String, ListOptions)} does with the default
     * options. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @return the roles
     */
    public Paged<ResourceRoleRead> all(String resource) {
        return all(resource, ListOptions.DEFAULT);
    }

    /**
     * Reads a role of a resource.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @return the role
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role
     * @throws PermitException if the call fails
     */
    public ResourceRoleRead get(String resource, String role) {
        return api.call(
                Call.inScope(GET, resource, role), ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Creates a role of a resource.
     *
     * @param resource the key or ID of the resource
     * @param role the role to create
     * @return the role as the API stored it
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, or the role names a permission or a
     *     role that the resource does not have
     * @throws ConflictException if the resource already has a role with this key
     * @throws PermitException if the call fails
     */
    public ResourceRoleRead create(String resource, ResourceRoleCreate role) {
        String body = JsonOutput.write(role, ModelAccess.codecs().encodeResourceRoleCreate());
        return api.call(
                Call.inScope(CREATE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Changes a role of a resource. Fields that the update leaves out stay as they are, and each
     * field that it has replaces the whole old value, except for {@code grantedTo}, see {@link
     * io.permit.client.model.DerivedRoleBlockEdit}. To add or remove single permissions, use {@link
     * #assignPermissions} and {@link #removePermissions}.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @param update the changes
     * @return the role after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role, or the update names a
     *     permission or a role that the resource does not have
     * @throws PermitException if the call fails
     */
    public ResourceRoleRead update(String resource, String role, ResourceRoleUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeResourceRoleUpdate());
        return api.call(
                Call.inScope(UPDATE, resource, role).withBody(body),
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Deletes a role of a resource with everything that belongs to it: its permissions, its
     * assignments to users and its derivations. The API also deletes the derivations that give
     * other roles to users who have this one. The roles that extend it stay, without the
     * permissions that they had from it.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role, unless an earlier attempt of
     *     this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource, String role) {
        api.run(Call.inScope(DELETE, resource, role));
    }

    /**
     * Reads the roles that a role extends, those that they extend, and so on.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @return the roles
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role
     * @throws PermitException if the call fails
     */
    public List<ResourceRoleRead> ancestors(String resource, String role) {
        return api.call(
                Call.inScope(ANCESTORS, resource, role),
                JsonInput.listIn("roles", ModelAccess.codecs().decodeResourceRoleRead()));
    }

    /**
     * Reads the roles that extend a role, those that extend them, and so on.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @return the roles
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role
     * @throws PermitException if the call fails
     */
    public List<ResourceRoleRead> descendants(String resource, String role) {
        return api.call(
                Call.inScope(DESCENDANTS, resource, role),
                JsonInput.listIn("roles", ModelAccess.codecs().decodeResourceRoleRead()));
    }

    /**
     * Adds permissions to a role of a resource, which keeps those that it has.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @param permissions the permissions, each only the key of an action or an action group of the
     *     resource, such as {@code read} and not {@code document:read}
     * @return the role after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, role, action or action group
     * @throws PermitException if the call fails
     */
    public ResourceRoleRead assignPermissions(
            String resource, String role, List<String> permissions) {
        String body =
                JsonOutput.write(permissions, ModelAccess.codecs().encodeAddRolePermissions());
        return api.call(
                Call.inScope(ASSIGN_PERMISSIONS, resource, role).withBody(body),
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Removes permissions from a role of a resource. Permissions that the role does not have are
     * skipped without an error, and so is a permission that is given with its resource.
     *
     * @param resource the key or ID of the resource
     * @param role the key or ID of the role
     * @param permissions the permissions, each only the key of an action or an action group of the
     *     resource, such as {@code read} and not {@code document:read}
     * @return the role after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role
     * @throws PermitException if the call fails
     */
    public ResourceRoleRead removePermissions(
            String resource, String role, List<String> permissions) {
        String body =
                JsonOutput.write(permissions, ModelAccess.codecs().encodeRemoveRolePermissions());
        return api.call(
                Call.inScope(REMOVE_PERMISSIONS, resource, role).withBody(body),
                ModelAccess.codecs().decodeResourceRoleRead());
    }

    /**
     * Creates a role derivation, which gives a role to users who have another role on a related
     * resource.
     *
     * <p>The API does not keep the settings of the rule, so users have the role without them from
     * this call on. For a rule with settings, use {@link #update} instead: give it all rules that
     * the role is to have in {@code grantedTo}, with the settings of the new one.
     *
     * @param resource the key or ID of the resource of the role that users get
     * @param role the key or ID of the role that users get
     * @param rule the role that users must have, its resource, and the relation between the two
     *     resources
     * @return the rule
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, role or relation
     * @throws ConflictException if the role already has this derivation
     * @throws PermitException if the call fails
     */
    public DerivedRoleRuleRead createRoleDerivation(
            String resource, String role, DerivedRoleRuleCreate rule) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodeDerivedRoleRuleCreate());
        return api.call(
                Call.inScope(CREATE_DERIVATION, resource, role).withBody(body),
                ModelAccess.codecs().decodeDerivedRoleRuleRead());
    }

    /**
     * Deletes a role derivation.
     *
     * @param resource the key or ID of the resource of the role that users get
     * @param role the key or ID of the role that users get
     * @param rule the role that users must have, its resource, and the relation between the two
     *     resources
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, role or derivation
     * @throws PermitException if the call fails
     */
    public void deleteRoleDerivation(String resource, String role, DerivedRoleRuleDelete rule) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodeDerivedRoleRuleDelete());
        api.run(Call.inScope(DELETE_DERIVATION, resource, role).withBody(body));
    }

    /**
     * Replaces the conditions for all derivations of a role, including those that it gets later.
     *
     * @param resource the key or ID of the resource of the role that users get
     * @param role the key or ID of the role that users get
     * @param conditions the new conditions
     * @return the conditions after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or role
     * @throws PermitException if the call fails
     */
    public RoleDerivationSettings updateRoleDerivationConditions(
            String resource, String role, RoleDerivationSettings conditions) {
        String body =
                JsonOutput.write(conditions, ModelAccess.codecs().encodeRoleDerivationSettings());
        return api.call(
                Call.inScope(UPDATE_DERIVATION_CONDITIONS, resource, role).withBody(body),
                ModelAccess.codecs().decodeRoleDerivationSettings());
    }
}
