package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceActionGroupCreate;
import io.permit.client.model.ResourceActionGroupRead;
import io.permit.client.model.ResourceActionGroupUpdate;

/**
 * The action groups of a resource. A group names several actions of the resource, so that one
 * permission can stand for all of them.
 *
 * <p>Get this service from {@link Permit#resourceActionGroups()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceActionGroupsExample.java">ResourceActionGroupsExample</a>
 */
public final class ResourceActionGroupsService {
    private static final Route LIST =
            new Route(
                    "list_resource_action_groups",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/action_groups");
    private static final Route GET =
            new Route(
                    "get_resource_action_group",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/action_groups/{action_group_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_action_group",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/action_groups");
    private static final Route UPDATE =
            new Route(
                    "update_resource_action_group",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/action_groups/{action_group_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource_action_group",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/action_groups/{action_group_id}");

    private final Caller api;

    ResourceActionGroupsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the action groups of a resource.
     *
     * @param resource the key or ID of the resource
     * @param options which action groups to list, and which page
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceActionGroupRead> list(
            String resource, ResourceActionGroupListOptions options) {
        return api.list(
                Call.inScope(LIST, resource).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeResourceActionGroupRead());
    }

    /**
     * Reads the first page of the action groups of a resource, as {@link #list(String,
     * ResourceActionGroupListOptions)} does with the default options.
     *
     * @param resource the key or ID of the resource
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceActionGroupRead> list(String resource) {
        return list(resource, ResourceActionGroupListOptions.builder().build());
    }

    /**
     * Returns all action groups of a resource that match. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @param options which action groups to list, the page to start at and the size of a page
     * @return the action groups
     */
    public Paged<ResourceActionGroupRead> all(
            String resource, ResourceActionGroupListOptions options) {
        return api.all(
                Call.inScope(LIST, resource).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeResourceActionGroupRead());
    }

    /**
     * Returns all action groups of a resource, as {@link #all(String,
     * ResourceActionGroupListOptions)} does with the default options. Only reading them sends
     * requests.
     *
     * @param resource the key or ID of the resource
     * @return the action groups
     */
    public Paged<ResourceActionGroupRead> all(String resource) {
        return all(resource, ResourceActionGroupListOptions.builder().build());
    }

    /**
     * Reads an action group.
     *
     * @param resource the key or ID of the resource
     * @param actionGroup the key or ID of the action group
     * @return the action group
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or action group
     * @throws PermitException if the call fails
     */
    public ResourceActionGroupRead get(String resource, String actionGroup) {
        return api.call(
                Call.inScope(GET, resource, actionGroup),
                ModelAccess.codecs().decodeResourceActionGroupRead());
    }

    /**
     * Creates an action group.
     *
     * @param resource the key or ID of the resource
     * @param actionGroup the action group to create
     * @return the action group as the API stored it
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the resource already has an action group or an action with this
     *     key
     * @throws NotFoundException if there is no such resource, or it does not have an action that
     *     the group names
     * @throws PermitException if the call fails
     */
    public ResourceActionGroupRead create(String resource, ResourceActionGroupCreate actionGroup) {
        String body =
                JsonOutput.write(
                        actionGroup, ModelAccess.codecs().encodeResourceActionGroupCreate());
        return api.call(
                Call.inScope(CREATE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceActionGroupRead());
    }

    /**
     * Changes an action group. Fields that the update leaves out stay as they are, and each field
     * that it has replaces the whole old value.
     *
     * @param resource the key or ID of the resource
     * @param actionGroup the key or ID of the action group
     * @param update the changes
     * @return the action group after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource, action group or action
     * @throws PermitException if the call fails
     */
    public ResourceActionGroupRead update(
            String resource, String actionGroup, ResourceActionGroupUpdate update) {
        String body =
                JsonOutput.write(update, ModelAccess.codecs().encodeResourceActionGroupUpdate());
        return api.call(
                Call.inScope(UPDATE, resource, actionGroup).withBody(body),
                ModelAccess.codecs().decodeResourceActionGroupRead());
    }

    /**
     * Deletes an action group, with the permissions that name it.
     *
     * @param resource the key or ID of the resource
     * @param actionGroup the key or ID of the action group
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or action group, unless an earlier
     *     attempt of this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource, String actionGroup) {
        api.run(Call.inScope(DELETE, resource, actionGroup));
    }
}
