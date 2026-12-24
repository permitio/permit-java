package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.RelationRead;

/**
 * The relations of a resource to other resources, such as a folder that is the parent of a
 * document. A relation is defined on its object, which is the document in this example, and names
 * its subject.
 *
 * <p>Get this service from {@link Permit#resourceRelations()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceRelationsExample.java">ResourceRelationsExample</a>
 */
public final class ResourceRelationsService {
    private static final Route LIST =
            new Route(
                    "list_resource_relations",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/relations");
    private static final Route GET =
            new Route(
                    "get_resource_relation",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/relations/{relation_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_relation",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/relations");
    private static final Route DELETE =
            new Route(
                    "delete_resource_relation",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/resources/{resource_id}/relations/{relation_id}");

    private final Caller api;

    ResourceRelationsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the relations of a resource.
     *
     * @param resource the key or ID of the resource
     * @param options which page to read
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<RelationRead> list(String resource, ListOptions options) {
        return api.list(
                Call.inScope(LIST, resource), options, ModelAccess.codecs().decodeRelationRead());
    }

    /**
     * Reads the first page of the relations of a resource, as {@link #list(String, ListOptions)}
     * does with the default options.
     *
     * @param resource the key or ID of the resource
     * @return the page, which is empty if there is no such resource
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<RelationRead> list(String resource) {
        return list(resource, ListOptions.DEFAULT);
    }

    /**
     * Returns all relations of a resource. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @param options the page to start at and the size of a page
     * @return the relations
     */
    public Paged<RelationRead> all(String resource, ListOptions options) {
        return api.all(
                Call.inScope(LIST, resource),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeRelationRead());
    }

    /**
     * Returns all relations of a resource, as {@link #all(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @param resource the key or ID of the resource
     * @return the relations
     */
    public Paged<RelationRead> all(String resource) {
        return all(resource, ListOptions.DEFAULT);
    }

    /**
     * Reads a relation.
     *
     * @param resource the key or ID of the resource
     * @param relation the key or ID of the relation
     * @return the relation
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or relation
     * @throws PermitException if the call fails
     */
    public RelationRead get(String resource, String relation) {
        return api.call(
                Call.inScope(GET, resource, relation), ModelAccess.codecs().decodeRelationRead());
    }

    /**
     * Creates a relation.
     *
     * @param resource the key or ID of the resource
     * @param relation the relation to create
     * @return the relation as the API stored it
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the resource already has a relation with this key
     * @throws NotFoundException if there is no such resource or subject resource
     * @throws PermitException if the call fails
     */
    public RelationRead create(String resource, RelationCreate relation) {
        String body = JsonOutput.write(relation, ModelAccess.codecs().encodeRelationCreate());
        return api.call(
                Call.inScope(CREATE, resource).withBody(body),
                ModelAccess.codecs().decodeRelationRead());
    }

    /**
     * Deletes a relation, with the relationship tuples and the role derivations that use it. Users
     * lose the access that they had through them.
     *
     * @param resource the key or ID of the resource
     * @param relation the key or ID of the relation
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such resource or relation, unless an earlier attempt
     *     of this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String resource, String relation) {
        api.run(Call.inScope(DELETE, resource, relation));
    }
}
