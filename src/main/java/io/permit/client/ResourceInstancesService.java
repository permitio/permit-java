package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceDetailedRead;
import io.permit.client.model.ResourceInstanceRead;
import io.permit.client.model.ResourceInstanceUpdate;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * The resource instances of an environment, which are the objects to protect, such as one document
 * in a tenant. A method that acts on one instance takes it with its resource, such as {@code
 * document:doc-1}, or takes its ID.
 *
 * <p>Attributes take numbers from -2^63 to 2^64-1. Send a larger number as text. An integer keeps
 * every digit, and a decimal is rounded to 64-bit floating point.
 *
 * <p>Get this service from {@link Permit#resourceInstances()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ResourceInstancesExample.java">ResourceInstancesExample</a>
 */
public final class ResourceInstancesService {
    private static final Route LIST =
            new Route(
                    "list_resource_instances",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances");
    private static final Route LIST_DETAILED =
            new Route(
                    "list_resource_instances_detailed",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances/detailed");
    private static final Route GET =
            new Route(
                    "get_resource_instance",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances/{instance_id}");
    private static final Route CREATE =
            new Route(
                    "create_resource_instance",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances");
    private static final Route UPDATE =
            new Route(
                    "update_resource_instance",
                    "PATCH",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances/{instance_id}");
    private static final Route DELETE =
            new Route(
                    "delete_resource_instance",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/resource_instances/{instance_id}");
    private static final Route BULK_REPLACE =
            new Route(
                    "bulk_replace_resource_instances",
                    "PUT",
                    "/v2/facts/{proj_id}/{env_id}/bulk/resource_instances");
    private static final Route BULK_DELETE =
            new Route(
                    "bulk_delete_resource_instances",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/bulk/resource_instances");

    private final Facts facts;

    ResourceInstancesService(Facts facts) {
        this.facts = facts;
    }

    /**
     * Returns a copy of this service for {@link #create} and {@link #update}, for which the PDP
     * container waits until the change reaches it. The other methods of the copy throw {@link
     * IllegalStateException}. This service does not change.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public ResourceInstancesService waitForSync(Duration timeout) {
        return new ResourceInstancesService(facts.waitForSync(new SyncWait(timeout, null)));
    }

    /**
     * Returns a copy of this service that waits, and sets what the PDP container does if the change
     * takes longer. See {@link #waitForSync(Duration)}.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @param policy what the container does after the wait
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public ResourceInstancesService waitForSync(Duration timeout, SyncPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new ResourceInstancesService(facts.waitForSync(new SyncWait(timeout, policy)));
    }

    /**
     * Reads one page of the resource instances, without their relationships. {@link
     * Page#totalCount()} is null. To count the instances, use {@link #listDetailed} with one item
     * on the page.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceInstanceRead> list(ResourceInstanceListOptions options) {
        return facts.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeResourceInstanceRead());
    }

    /**
     * Reads the first page of the resource instances, without their relationships, as {@link
     * #list(ResourceInstanceListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceInstanceRead> list() {
        return list(ResourceInstanceListOptions.builder().build());
    }

    /**
     * Returns all resource instances that match, without their relationships. Only reading them
     * sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the instances
     */
    public Paged<ResourceInstanceRead> all(ResourceInstanceListOptions options) {
        return facts.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeResourceInstanceRead());
    }

    /**
     * Returns all resource instances, without their relationships, as {@link
     * #all(ResourceInstanceListOptions)} does with the default options. Only reading them sends
     * requests.
     *
     * @return the instances
     */
    public Paged<ResourceInstanceRead> all() {
        return all(ResourceInstanceListOptions.builder().build());
    }

    /**
     * Reads one page of the resource instances, with their relationships.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceInstanceDetailedRead> listDetailed(ResourceInstanceListOptions options) {
        return facts.list(
                Call.inScope(LIST_DETAILED).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeResourceInstanceDetailedRead());
    }

    /**
     * Reads the first page of the resource instances, with their relationships, as {@link
     * #listDetailed(ResourceInstanceListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ResourceInstanceDetailedRead> listDetailed() {
        return listDetailed(ResourceInstanceListOptions.builder().build());
    }

    /**
     * Returns all resource instances that match, with their relationships. Only reading them sends
     * requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the instances
     */
    public Paged<ResourceInstanceDetailedRead> allDetailed(ResourceInstanceListOptions options) {
        return facts.all(
                Call.inScope(LIST_DETAILED).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeResourceInstanceDetailedRead());
    }

    /**
     * Returns all resource instances, with their relationships, as {@link
     * #allDetailed(ResourceInstanceListOptions)} does with the default options. Only reading them
     * sends requests.
     *
     * @return the instances
     */
    public Paged<ResourceInstanceDetailedRead> allDetailed() {
        return allDetailed(ResourceInstanceListOptions.builder().build());
    }

    /**
     * Reads a resource instance.
     *
     * @param instance the instance, such as {@code document:doc-1}, or its ID
     * @return the instance
     * @throws IllegalArgumentException if the instance is blank, is {@code .} or {@code ..}, also
     *     as a part between backslashes, or holds a character that a path cannot hold, such as a
     *     slash. Also if it is {@code detailed}, which leads to {@link #listDetailed()}. Name an
     *     instance with this key by its resource too, such as {@code document:detailed}.
     * @throws NotFoundException if there is no such instance
     * @throws PermitException if the call fails
     */
    public ResourceInstanceRead get(String instance) {
        if ("detailed".equals(instance)) {
            throw new IllegalArgumentException(
                    "The API does not read detailed as an instance. Name the instance by its"
                            + " resource too, such as document:detailed.");
        }
        return facts.call(
                Call.inScope(GET, instance), ModelAccess.codecs().decodeResourceInstanceRead());
    }

    /**
     * Creates a resource instance. This call can wait, see {@link #waitForSync(Duration)}.
     *
     * @param instance the instance to create
     * @return the instance as the API stored it
     * @throws ConflictException if the resource already has an instance with this key
     * @throws NotFoundException if there is no such resource or tenant
     * @throws PermitException if the call fails
     */
    public ResourceInstanceRead create(ResourceInstanceCreate instance) {
        String body =
                JsonOutput.write(instance, ModelAccess.codecs().encodeResourceInstanceCreate());
        return facts.call(
                Call.inScope(CREATE).withBody(body),
                ModelAccess.codecs().decodeResourceInstanceRead());
    }

    /**
     * Changes the attributes of a resource instance. New attributes replace all old ones. This call
     * can wait, see {@link #waitForSync(Duration)}.
     *
     * @param instance the instance, such as {@code document:doc-1}, or its ID
     * @param update the changes
     * @return the instance after the change
     * @throws IllegalArgumentException if the instance is blank, is {@code .} or {@code ..}, also
     *     as a part between backslashes, or holds a character that a path cannot hold, such as a
     *     slash
     * @throws NotFoundException if there is no such instance
     * @throws PermitException if the call fails
     */
    public ResourceInstanceRead update(String instance, ResourceInstanceUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeResourceInstanceUpdate());
        return facts.call(
                Call.inScope(UPDATE, instance).withBody(body),
                ModelAccess.codecs().decodeResourceInstanceRead());
    }

    /**
     * Deletes a resource instance, with its relationship tuples and the assignments of roles on it.
     *
     * @param instance the instance, such as {@code document:doc-1}, or its ID
     * @throws IllegalArgumentException if the instance is blank, is {@code .} or {@code ..}, also
     *     as a part between backslashes, or holds a character that a path cannot hold, such as a
     *     slash
     * @throws NotFoundException if there is no such instance, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String instance) {
        facts.run(Call.inScope(DELETE, instance));
    }

    /**
     * Creates each resource instance that does not exist, and replaces the attributes of each one
     * that does. An instance that exists loses its attributes if the new definition leaves them
     * out, and stays in its tenant even if the new definition names another. If the call fails with
     * an error of the API, it changes nothing.
     *
     * @param instances the instances, at least one and at most 1000, and each instance only once.
     *     Each has the keys of its resource and its tenant, because the API does not take IDs here.
     * @throws NotFoundException if an instance names a resource or a tenant that does not exist
     * @throws PermitException if the call fails
     */
    public void bulkReplace(List<ResourceInstanceCreate> instances) {
        String body =
                JsonOutput.write(
                        instances,
                        ModelAccess.codecs().encodeResourceInstanceCreateBulkOperation());
        facts.run(Call.inScope(BULK_REPLACE).withBody(body));
    }

    /**
     * Deletes resource instances, as {@link #delete} does. Those that do not exist are skipped.
     *
     * @param instances the instances, at least one and at most 1000, each with its resource, such
     *     as {@code document:doc-1}. The API does not take IDs here.
     * @throws NotFoundException if an instance names a resource that does not exist. The call then
     *     deletes nothing.
     * @throws PermitException if the call fails
     */
    public void bulkDelete(List<String> instances) {
        String body =
                JsonOutput.write(
                        instances,
                        ModelAccess.codecs().encodeResourceInstanceDeleteBulkOperation());
        facts.run(Call.inScope(BULK_DELETE).withBody(body));
    }
}
