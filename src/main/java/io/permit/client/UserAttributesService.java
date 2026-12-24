package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.ResourceAttributeUpdate;

/**
 * The attributes that users can have, with the type of each one. Conditions of a user set can use
 * them.
 *
 * <p>Get this service from {@link Permit#userAttributes()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/UserAttributesExample.java">UserAttributesExample</a>
 */
public final class UserAttributesService {
    private static final Route LIST =
            new Route(
                    "list_user_attributes",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/users/attributes");
    private static final Route GET =
            new Route(
                    "get_user_attribute",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/users/attributes/{attribute_id}");
    private static final Route CREATE =
            new Route(
                    "create_user_attribute",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/users/attributes");
    private static final Route UPDATE =
            new Route(
                    "update_user_attribute",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/users/attributes/{attribute_id}");
    private static final Route DELETE =
            new Route(
                    "delete_user_attribute",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/users/attributes/{attribute_id}");

    private final Caller api;

    UserAttributesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the user attributes.
     *
     * @param options which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceAttributeRead> list(ListOptions options) {
        return api.list(
                Call.inScope(LIST), options, ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Reads the first page of the user attributes, as {@link #list(ListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceAttributeRead> list() {
        return list(ListOptions.DEFAULT);
    }

    /**
     * Returns all user attributes. Only reading them sends requests.
     *
     * @param options the page to start at and the size of a page
     * @return the attributes
     */
    public Paged<ResourceAttributeRead> all(ListOptions options) {
        return api.all(
                Call.inScope(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Returns all user attributes, as {@link #all(ListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the attributes
     */
    public Paged<ResourceAttributeRead> all() {
        return all(ListOptions.DEFAULT);
    }

    /**
     * Reads a user attribute.
     *
     * @param attribute the key or ID of the attribute
     * @return the attribute
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such attribute
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead get(String attribute) {
        return api.call(
                Call.inScope(GET, attribute), ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Creates a user attribute.
     *
     * @param attribute the attribute to create
     * @return the attribute as the API stored it
     * @throws ConflictException if users already have an attribute with this key
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead create(ResourceAttributeCreate attribute) {
        String body =
                JsonOutput.write(attribute, ModelAccess.codecs().encodeResourceAttributeCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body),
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Changes a user attribute. Fields that the update leaves out stay as they are, and each field
     * that it has replaces the whole old value.
     *
     * @param attribute the key or ID of the attribute
     * @param update the changes
     * @return the attribute after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such attribute
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead update(String attribute, ResourceAttributeUpdate update) {
        String body =
                JsonOutput.write(update, ModelAccess.codecs().encodeResourceAttributeUpdate());
        return api.call(
                Call.inScope(UPDATE, attribute).withBody(body),
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Deletes a user attribute. The API does not delete the user sets whose conditions use it, or
     * their rules. Change those first, because a policy reads a deleted attribute as undefined.
     *
     * @param attribute the key or ID of the attribute
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such attribute, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String attribute) {
        api.run(Call.inScope(DELETE, attribute));
    }
}
