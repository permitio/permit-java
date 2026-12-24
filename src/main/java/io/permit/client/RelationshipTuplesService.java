package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.RelationshipTupleCreate;
import io.permit.client.model.RelationshipTupleDelete;
import io.permit.client.model.RelationshipTupleDetailedRead;
import io.permit.client.model.RelationshipTupleRead;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * The relationship tuples of an environment. A tuple connects two resource instances with a
 * relation: the subject {@code folder:f1} is the {@code parent} of the object {@code
 * document:doc-1}. For the relations themselves, see {@link ResourceRelationsService}.
 *
 * <p>Get this service from {@link Permit#relationshipTuples()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/RelationshipTuplesExample.java">RelationshipTuplesExample</a>
 */
public final class RelationshipTuplesService {
    private static final Route LIST =
            new Route(
                    "list_relationship_tuples",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples");
    private static final Route LIST_DETAILED =
            new Route(
                    "list_relationship_tuples_detailed",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples/detailed");
    private static final Route CREATE =
            new Route(
                    "create_relationship_tuple",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples",
                    Resend.IF_FAILED);
    private static final Route DELETE =
            new Route(
                    "delete_relationship_tuple",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples");
    private static final Route BULK_CREATE =
            new Route(
                    "bulk_create_relationship_tuples",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples/bulk",
                    Resend.IF_FAILED);
    private static final Route BULK_DELETE =
            new Route(
                    "bulk_delete_relationship_tuples",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/relationship_tuples/bulk");

    private final Facts facts;

    RelationshipTuplesService(Facts facts) {
        this.facts = facts;
    }

    /**
     * Returns a copy of this service for {@link #create}, for which the PDP container waits until
     * the tuple reaches it. The other methods of the copy throw {@link IllegalStateException}. This
     * service does not change.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public RelationshipTuplesService waitForSync(Duration timeout) {
        return new RelationshipTuplesService(facts.waitForSync(new SyncWait(timeout, null)));
    }

    /**
     * Returns a copy of this service that waits, and sets what the PDP container does if the tuple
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
    public RelationshipTuplesService waitForSync(Duration timeout, SyncPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new RelationshipTuplesService(facts.waitForSync(new SyncWait(timeout, policy)));
    }

    /**
     * Reads one page of the relationship tuples. {@link Page#totalCount()} is null. To count the
     * tuples, use {@link #listDetailed} with one item on the page.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RelationshipTupleRead> list(RelationshipTupleListOptions options) {
        return facts.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeRelationshipTupleRead());
    }

    /**
     * Reads the first page of the relationship tuples, as {@link
     * #list(RelationshipTupleListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RelationshipTupleRead> list() {
        return list(RelationshipTupleListOptions.builder().build());
    }

    /**
     * Returns all relationship tuples that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the tuples
     */
    public Paged<RelationshipTupleRead> all(RelationshipTupleListOptions options) {
        return facts.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRelationshipTupleRead());
    }

    /**
     * Returns all relationship tuples, as {@link #all(RelationshipTupleListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @return the tuples
     */
    public Paged<RelationshipTupleRead> all() {
        return all(RelationshipTupleListOptions.builder().build());
    }

    /**
     * Reads one page of the relationship tuples, with the details of the subject, the relation, the
     * object and the tenant of each.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RelationshipTupleDetailedRead> listDetailed(RelationshipTupleListOptions options) {
        return facts.list(
                Call.inScope(LIST_DETAILED).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeRelationshipTupleDetailedRead());
    }

    /**
     * Reads the first page of the relationship tuples, with their details, as {@link
     * #listDetailed(RelationshipTupleListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RelationshipTupleDetailedRead> listDetailed() {
        return listDetailed(RelationshipTupleListOptions.builder().build());
    }

    /**
     * Returns all relationship tuples that match, with the details of the subject, the relation,
     * the object and the tenant of each. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the tuples
     */
    public Paged<RelationshipTupleDetailedRead> allDetailed(RelationshipTupleListOptions options) {
        return facts.all(
                Call.inScope(LIST_DETAILED).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRelationshipTupleDetailedRead());
    }

    /**
     * Returns all relationship tuples, with their details, as {@link
     * #allDetailed(RelationshipTupleListOptions)} does with the default options. Only reading them
     * sends requests.
     *
     * @return the tuples
     */
    public Paged<RelationshipTupleDetailedRead> allDetailed() {
        return allDetailed(RelationshipTupleListOptions.builder().build());
    }

    /**
     * Creates a relationship tuple, or returns the one that exists already. A resource instance
     * that does not exist is created too. If neither exists, the tuple needs a tenant. This call
     * can wait, see {@link #waitForSync(Duration)}.
     *
     * <p>If one of the two instances exists, the other is created in the tenant of that one, so
     * give that tenant or none. The returned tuple names the tenant.
     *
     * @param tuple the tuple to create
     * @return the tuple as the API stored it
     * @throws NotFoundException if the two resources do not have such a relation
     * @throws PermitException if the call fails, for example because the two instances are in
     *     different tenants
     */
    public RelationshipTupleRead create(RelationshipTupleCreate tuple) {
        String body = JsonOutput.write(tuple, ModelAccess.codecs().encodeRelationshipTupleCreate());
        return facts.call(
                Call.inScope(CREATE).withBody(body),
                ModelAccess.codecs().decodeRelationshipTupleRead());
    }

    /**
     * Deletes a relationship tuple. If both instances exist but the tuple does not, this does
     * nothing.
     *
     * @param tuple the tuple to delete
     * @throws NotFoundException if there is no such subject, relation or object
     * @throws PermitException if the call fails
     */
    public void delete(RelationshipTupleDelete tuple) {
        String body = JsonOutput.write(tuple, ModelAccess.codecs().encodeRelationshipTupleDelete());
        facts.run(Call.inScope(DELETE).withBody(body));
    }

    /**
     * Creates relationship tuples, as {@link #create} does. Those that exist already stay as they
     * are. If the call fails with an error of the API, it creates nothing.
     *
     * @param tuples the tuples, at least one and at most 1000. If neither instance of a tuple
     *     exists, it needs the key of a tenant, because the API does not take an ID here.
     * @throws NotFoundException if a tuple names a relation that does not exist
     * @throws PermitException if the call fails
     */
    public void bulkCreate(List<RelationshipTupleCreate> tuples) {
        String body =
                JsonOutput.write(
                        tuples, ModelAccess.codecs().encodeRelationshipTupleCreateBulkOperation());
        facts.run(Call.inScope(BULK_CREATE).withBody(body));
    }

    /**
     * Deletes relationship tuples. Tuples that do not exist between two instances that do are
     * skipped.
     *
     * @param tuples the tuples, at least one and at most 1000
     * @throws NotFoundException if a tuple names a subject, a relation or an object that does not
     *     exist. The call then deletes nothing.
     * @throws PermitException if the call fails
     */
    public void bulkDelete(List<RelationshipTupleDelete> tuples) {
        String body =
                JsonOutput.write(
                        tuples, ModelAccess.codecs().encodeRelationshipTupleDeleteBulkOperation());
        facts.run(Call.inScope(BULK_DELETE).withBody(body));
    }
}
