package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceRead;
import io.permit.client.model.ResourceReplace;
import io.permit.client.model.ResourceUpdate;

/**
 * The resources of an environment. A resource is a type of object to protect, such as {@code
 * document}, with its actions, attributes, roles and relations.
 *
 * <p>Get this service from {@link Permit#resources()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourcesExample.java">ResourcesExample</a>
 */
public final class ResourcesService {
    private static final Route LIST =
            new Route("list_resources", "GET", "/v2/schema/{proj_id}/{env_id}/resources");
    private static final Route GET =
            new Route(
                    "get_resource", "GET", "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}");
    private static final Route CREATE =
            new Route("create_resource", "POST", "/v2/schema/{proj_id}/{env_id}/resources");
    private static final Route UPDATE =
            new Route(
                    "update_resource",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}");
    private static final Route REPLACE =
            new Route(
                    "replace_resource",
                    "PUT",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}");

    private final Caller api;

    ResourcesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the resources.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceRead> list(ResourceListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Reads the first page of the resources, without those that Permit defines itself, as {@link
     * #list(ResourceListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceRead> list() {
        return list(ResourceListOptions.builder().build());
    }

    /**
     * Returns all resources that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the resources
     */
    public Paged<ResourceRead> all(ResourceListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Returns all resources, without those that Permit defines itself, as {@link
     * #all(ResourceListOptions)} does with the default options. Only reading them sends requests.
     *
     * @return the resources
     */
    public Paged<ResourceRead> all() {
        return all(ResourceListOptions.builder().build());
    }

    /**
     * Reads a resource.
     *
     * @param resource the key or ID of the resource
     * @return the resource
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource
     * @throws PermitException if the call fails
     */
    public ResourceRead get(String resource) {
        return api.call(Call.inScope(GET, resource), ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Creates a resource, with the actions, attributes, roles and relations that it names.
     *
     * @param resource the resource to create
     * @return the resource as the API stored it
     * @throws ConflictException if there is already a resource or a tenant role with this key
     * @throws NotFoundException if the resource names another resource, a role or a permission that
     *     does not exist
     * @throws PermitException if the call fails
     */
    public ResourceRead create(ResourceCreate resource) {
        String body = JsonOutput.write(resource, ModelAccess.codecs().encodeResourceCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Changes a resource. Fields that the update leaves out stay as they are, and each field that
     * it has replaces the whole old value.
     *
     * <p>So new actions, attributes, roles or relations must name all that the resource is to keep.
     * The API deletes the others, with all that {@link ResourceActionsService#delete}, {@link
     * ResourceAttributesService#delete}, {@link ResourceRolesService#delete} and {@link
     * ResourceRelationsService#delete} delete, and users can lose access. One that stays keeps the
     * fields that its new definition leaves out. For the {@code grantedTo} of a role, see {@link
     * io.permit.client.model.DerivedRoleBlockEdit}. A relation that stays gets a new description
     * from the API, which replaces your own.
     *
     * @param resource the key or ID of the resource
     * @param update the changes
     * @return the resource after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, or the update names another resource,
     *     a role or a permission that does not exist
     * @throws PermitException if the call fails
     */
    public ResourceRead update(String resource, ResourceUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeResourceUpdate());
        return api.call(
                Call.inScope(UPDATE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Replaces the definition of a resource, or creates the resource if there is none.
     *
     * <p>This removes the actions that the new definition does not have, and the permissions to
     * perform them. Leaving out the URN resets it. The description, type attributes, attributes,
     * roles and relations stay as they are when the new definition leaves them out. When it has
     * attributes, roles or relations, they replace all old ones, as in {@link #update}.
     *
     * @param resource the key or ID of the resource
     * @param replacement the new definition
     * @return the resource after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if the definition names another resource, a role or a permission
     *     that does not exist
     * @throws PermitException if the call fails
     */
    public ResourceRead replace(String resource, ResourceReplace replacement) {
        String body = JsonOutput.write(replacement, ModelAccess.codecs().encodeResourceReplace());
        return api.call(
                Call.inScope(REPLACE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceRead());
    }

    /**
     * Deletes a resource with everything that belongs to it: its actions, action groups,
     * attributes, relations, roles with their assignments, resource sets with their rules, and
     * instances with their relationship tuples. The API also deletes the relations of other
     * resources to it, and the role derivations that use them.
     *
     * @param resource the key or ID of the resource
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource) {
        api.run(Call.inScope(DELETE, resource));
    }
}
