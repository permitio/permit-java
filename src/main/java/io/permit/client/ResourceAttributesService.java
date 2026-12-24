package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.ResourceAttributeUpdate;

/**
 * The attributes that instances of a resource can have, with the type of each one. Conditions of a
 * resource set can use them.
 *
 * <p>Get this service from {@link Permit#resourceAttributes()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceAttributesExample.java">ResourceAttributesExample</a>
 */
public final class ResourceAttributesService {
    private static final Route LIST =
            new Route(
                    "list_resource_attributes",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/attributes");
    private static final Route GET =
            new Route(
                    "get_resource_attribute",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/attributes/{attribute_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_attribute",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/attributes");
    private static final Route UPDATE =
            new Route(
                    "update_resource_attribute",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/attributes/{attribute_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource_attribute",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/attributes/{attribute_id}");

    private final Caller api;

    ResourceAttributesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the attributes of a resource.
     *
     * @param resource the key or ID of the resource
     * @param options which page to read
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceAttributeRead> list(String resource, ListOptions options) {
        return api.list(
                Call.inScope(LIST, resource),
                options,
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Reads the first page of the attributes of a resource, as {@link #list(String, ListOptions)}
     * does with the default options.
     *
     * @param resource the key or ID of the resource
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<ResourceAttributeRead> list(String resource) {
        return list(resource, ListOptions.DEFAULT);
    }

    /**
     * Returns all attributes of a resource. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @param options the page to start at and the size of a page
     * @return the attributes
     */
    public Paged<ResourceAttributeRead> all(String resource, ListOptions options) {
        return api.all(
                Call.inScope(LIST, resource),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Returns all attributes of a resource, as {@link #all(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @return the attributes
     */
    public Paged<ResourceAttributeRead> all(String resource) {
        return all(resource, ListOptions.DEFAULT);
    }

    /**
     * Reads an attribute.
     *
     * @param resource the key or ID of the resource
     * @param attribute the key or ID of the attribute
     * @return the attribute
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or attribute
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead get(String resource, String attribute) {
        return api.call(
                Call.inScope(GET, resource, attribute),
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Creates an attribute.
     *
     * @param resource the key or ID of the resource
     * @param attribute the attribute to create
     * @return the attribute as the API stored it
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the resource already has an attribute with this key
     * @throws NotFoundException if there is no such resource
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead create(String resource, ResourceAttributeCreate attribute) {
        String body =
                JsonOutput.write(attribute, ModelAccess.codecs().encodeResourceAttributeCreate());
        return api.call(
                Call.inScope(CREATE, resource).withBody(body),
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Changes an attribute. Fields that the update leaves out stay as they are, and each field that
     * it has replaces the whole old value.
     *
     * @param resource the key or ID of the resource
     * @param attribute the key or ID of the attribute
     * @param update the changes
     * @return the attribute after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or attribute
     * @throws PermitException if the call fails
     */
    public ResourceAttributeRead update(
            String resource, String attribute, ResourceAttributeUpdate update) {
        String body =
                JsonOutput.write(update, ModelAccess.codecs().encodeResourceAttributeUpdate());
        return api.call(
                Call.inScope(UPDATE, resource, attribute).withBody(body),
                ModelAccess.codecs().decodeResourceAttributeRead());
    }

    /**
     * Deletes an attribute. The API also deletes the resource sets of this resource whose
     * conditions use it, with the sets below them and the rules of all these sets, so users can
     * lose access. It keeps a set that uses the attribute only inside a {@code not}, and the sets
     * of other resources.
     *
     * @param resource the key or ID of the resource
     * @param attribute the key or ID of the attribute
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or attribute, unless an earlier
     *     attempt of this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource, String attribute) {
        api.run(Call.inScope(DELETE, resource, attribute));
    }
}
