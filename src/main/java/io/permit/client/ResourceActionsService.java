package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceActionCreate;
import io.permit.client.model.ResourceActionRead;
import io.permit.client.model.ResourceActionUpdate;

/**
 * The actions of a resource, such as {@code read}. A role or a condition set permits a user to
 * perform an action on a resource.
 *
 * <p>Get this service from {@link Permit#resourceActions()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceActionsExample.java">ResourceActionsExample</a>
 */
public final class ResourceActionsService {
    private static final Route LIST =
            new Route(
                    "list_resource_actions",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/actions");
    private static final Route GET =
            new Route(
                    "get_resource_action",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/actions/{action_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_action",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/actions");
    private static final Route UPDATE =
            new Route(
                    "update_resource_action",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/actions/{action_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource_action",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/actions/{action_id}");

    private final Caller api;

    ResourceActionsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the actions of a resource.
     *
     * @param resource the key or ID of the resource
     * @param options which actions to list, and which page
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceActionRead> list(String resource, ResourceActionListOptions options) {
        return api.list(
                Call.inScope(LIST, resource).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeResourceActionRead());
    }

    /**
     * Reads the first page of the actions of a resource, as {@link #list(String,
     * ResourceActionListOptions)} does with the default options.
     *
     * @param resource the key or ID of the resource
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceActionRead> list(String resource) {
        return list(resource, ResourceActionListOptions.builder().build());
    }

    /**
     * Returns all actions of a resource that match. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @param options which actions to list, the page to start at and the size of a page
     * @return the actions
     */
    public Paged<ResourceActionRead> all(String resource, ResourceActionListOptions options) {
        return api.all(
                Call.inScope(LIST, resource).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeResourceActionRead());
    }

    /**
     * Returns all actions of a resource, as {@link #all(String, ResourceActionListOptions)} does
     * with the default options. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @return the actions
     */
    public Paged<ResourceActionRead> all(String resource) {
        return all(resource, ResourceActionListOptions.builder().build());
    }

    /**
     * Reads an action.
     *
     * @param resource the key or ID of the resource
     * @param action the key or ID of the action
     * @return the action
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or action
     * @throws PermitException if the call fails
     */
    public ResourceActionRead get(String resource, String action) {
        return api.call(
                Call.inScope(GET, resource, action),
                ModelAccess.codecs().decodeResourceActionRead());
    }

    /**
     * Creates an action.
     *
     * @param resource the key or ID of the resource
     * @param action the action to create
     * @return the action as the API stored it
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the resource already has an action or an action group with this
     *     key
     * @throws NotFoundException if there is no such resource
     * @throws PermitException if the call fails
     */
    public ResourceActionRead create(String resource, ResourceActionCreate action) {
        String body = JsonOutput.write(action, ModelAccess.codecs().encodeResourceActionCreate());
        return api.call(
                Call.inScope(CREATE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceActionRead());
    }

    /**
     * Changes an action. Fields that the update leaves out stay as they are, and each field that it
     * has replaces the whole old value.
     *
     * @param resource the key or ID of the resource
     * @param action the key or ID of the action
     * @param update the changes
     * @return the action after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or action
     * @throws PermitException if the call fails
     */
    public ResourceActionRead update(String resource, String action, ResourceActionUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeResourceActionUpdate());
        return api.call(
                Call.inScope(UPDATE, resource, action).withBody(body),
                ModelAccess.codecs().decodeResourceActionRead());
    }

    /**
     * Deletes an action, with the permissions and the condition set rules that allow it. Action
     * groups lose it too.
     *
     * @param resource the key or ID of the resource
     * @param action the key or ID of the action
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or action, unless an earlier attempt
     *     of this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource, String action) {
        api.run(Call.inScope(DELETE, resource, action));
    }
}
