package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Query;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.BulkRoleAssignmentReport;
import io.permit.client.model.BulkRoleUnassignmentReport;
import io.permit.client.model.MissingUserPolicy;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleAssignmentDetailedRead;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.RoleAssignmentRemove;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * The role assignments of an environment. An assignment gives a user a role in a tenant, or on one
 * resource instance.
 *
 * <p>The first role in a tenant also makes the user a member of the tenant, and removing the last
 * one ends the membership.
 *
 * <p>Get this service from {@link Permit#roleAssignments()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/RoleAssignmentsExample.java">RoleAssignmentsExample</a>
 */
public final class RoleAssignmentsService {
    /**
     * The role with which the API only adds the user to the tenant, as a body has it. A value of
     * another field cannot look like this, because JSON escapes its quotes.
     */
    private static final String TENANT_ASSOCIATION = "\"role\":\"__role_tenant_association\"";

    /** The most items that the lists of role assignments accept for a page. */
    static final int MAX_PER_PAGE = 1000;

    static final Route LIST =
            new Route(
                    "list_role_assignments",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/role_assignments");
    private static final Route LIST_DETAILED =
            new Route(
                    "list_role_assignments_detailed",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/role_assignments/detailed");
    private static final Route ASSIGN =
            new Route(
                    "assign_role",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/role_assignments",
                    Resend.IF_FAILED);
    private static final Route UNASSIGN =
            new Route("unassign_role", "DELETE", "/v2/facts/{proj_id}/{env_id}/role_assignments");
    private static final Route BULK_ASSIGN =
            new Route(
                    "bulk_assign_role",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/role_assignments/bulk",
                    Resend.IF_FAILED);
    private static final Route BULK_UNASSIGN =
            new Route(
                    "bulk_unassign_role",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/role_assignments/bulk");

    private final Facts facts;

    RoleAssignmentsService(Facts facts) {
        this.facts = facts;
    }

    /**
     * Returns a copy of this service for {@link #assign} and {@link #unassign}, for which the PDP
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
    public RoleAssignmentsService waitForSync(Duration timeout) {
        return new RoleAssignmentsService(facts.waitForSync(new SyncWait(timeout, null)));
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
    public RoleAssignmentsService waitForSync(Duration timeout, SyncPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new RoleAssignmentsService(facts.waitForSync(new SyncWait(timeout, policy)));
    }

    /**
     * Reads one page of the role assignments.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws NotFoundException if there is no such resource or resource instance to filter by
     * @throws PermitException if the call fails
     */
    public Page<RoleAssignmentRead> list(RoleAssignmentListOptions options) {
        Query query =
                options.filters()
                        .add("include_total_count", options.includeTotalCount() ? "true" : null);
        return facts.list(
                Call.inScope(LIST).withQuery(query),
                options.page(),
                ModelAccess.codecs().decodeRoleAssignmentRead());
    }

    /**
     * Reads the first page of the role assignments, as {@link #list(RoleAssignmentListOptions)}
     * does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RoleAssignmentRead> list() {
        return list(RoleAssignmentListOptions.builder().build());
    }

    /**
     * Returns all role assignments that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the assignments
     */
    public Paged<RoleAssignmentRead> all(RoleAssignmentListOptions options) {
        return facts.all(
                Call.inScope(LIST).withQuery(options.filters()),
                MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRoleAssignmentRead());
    }

    /**
     * Returns all role assignments, as {@link #all(RoleAssignmentListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @return the assignments
     */
    public Paged<RoleAssignmentRead> all() {
        return all(RoleAssignmentListOptions.builder().build());
    }

    /**
     * Reads one page of the role assignments, with the details of the user, the role, the tenant
     * and the resource instance of each.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws NotFoundException if there is no such resource or resource instance to filter by
     * @throws PermitException if the call fails
     */
    public Page<RoleAssignmentDetailedRead> listDetailed(RoleAssignmentListOptions options) {
        return facts.list(
                Call.inScope(LIST_DETAILED).withQuery(options.filters()),
                options.page(),
                ModelAccess.codecs().decodeRoleAssignmentDetailedRead());
    }

    /**
     * Reads the first page of the role assignments, with their details, as {@link
     * #listDetailed(RoleAssignmentListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<RoleAssignmentDetailedRead> listDetailed() {
        return listDetailed(RoleAssignmentListOptions.builder().build());
    }

    /**
     * Returns all role assignments that match, with the details of the user, the role, the tenant
     * and the resource instance of each. Only reading them sends requests.
     *
     * <p>The API leaves an assignment out of its page if the user or the role no longer exists. A
     * page that has only such assignments is empty and ends the loop, although others can follow.
     * This is most likely with small pages, so keep the default of 1000, or use {@link #all}, which
     * has these assignments too.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the assignments
     */
    public Paged<RoleAssignmentDetailedRead> allDetailed(RoleAssignmentListOptions options) {
        return facts.all(
                Call.inScope(LIST_DETAILED).withQuery(options.filters()),
                MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRoleAssignmentDetailedRead());
    }

    /**
     * Returns all role assignments, with their details, as {@link
     * #allDetailed(RoleAssignmentListOptions)} does with the default options. Only reading them
     * sends requests.
     *
     * @return the assignments
     */
    public Paged<RoleAssignmentDetailedRead> allDetailed() {
        return allDetailed(RoleAssignmentListOptions.builder().build());
    }

    /**
     * Returns a call that assigns a role. The API accepts the same assignment twice, but answers
     * 409 if it has to add a user to a tenant twice. A second request would then report the first
     * one as a conflict.
     */
    static Call assigning(Route route, String body, String... keys) {
        boolean once = body.contains(TENANT_ASSOCIATION);
        Route used = once ? route.withResend(Resend.IF_REFUSED) : route;
        return Call.inScope(used, keys).withBody(body);
    }

    /**
     * Assigns a role to a user, or returns the assignment that exists already. It needs a tenant, a
     * resource instance or both. With both, a resource instance that does not exist is created in
     * the tenant, unless it is given by its ID. This call can wait, see {@link
     * #waitForSync(Duration)}.
     *
     * @param assignment the assignment to create
     * @return the assignment as the API stored it
     * @throws ConflictException if the resource instance is in another tenant, or if another call
     *     for the same assignment runs at the same moment
     * @throws NotFoundException if there is no such user, role, tenant or resource instance
     * @throws PermitException if the call fails
     */
    public RoleAssignmentRead assign(RoleAssignmentCreate assignment) {
        String body =
                JsonOutput.write(assignment, ModelAccess.codecs().encodeRoleAssignmentCreate());
        return facts.call(assigning(ASSIGN, body), ModelAccess.codecs().decodeRoleAssignmentRead());
    }

    /**
     * Removes a role from a user. This call can wait, see {@link #waitForSync(Duration)}.
     *
     * @param assignment the assignment to remove
     * @throws NotFoundException if the user does not have this role there, for example because an
     *     earlier attempt of this call removed it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void unassign(RoleAssignmentRemove assignment) {
        String body =
                JsonOutput.write(assignment, ModelAccess.codecs().encodeRoleAssignmentRemove());
        facts.run(Call.inScope(UNASSIGN).withBody(body));
    }

    /**
     * Assigns roles to users, as {@link #assign} does. If a user does not exist, the call fails and
     * assigns nothing. This is {@link #bulkAssign(List, MissingUserPolicy)} with {@link
     * MissingUserPolicy#FAIL}.
     *
     * <p>The client sends the request again after a server error or a lost reply. The count is that
     * of the last request, and leaves out what an earlier one assigned.
     *
     * @param assignments the assignments, at least one. One on a resource instance that does not
     *     exist needs the key of a tenant, because the API does not take an ID here.
     * @return how many assignments are new. Those that existed already do not count.
     * @throws ConflictException if a resource instance is in another tenant
     * @throws ForbiddenException if there are more assignments than the API allows in one call, or
     *     the API key may not assign roles
     * @throws NotFoundException if there is no such user, role or tenant, or no resource instance
     *     with the given ID
     * @throws PermitException if the call fails, for example with status 400 because there is no
     *     resource instance with the given key, and the assignment has no tenant
     */
    public BulkRoleAssignmentReport bulkAssign(List<RoleAssignmentCreate> assignments) {
        return bulkAssign(assignments, MissingUserPolicy.FAIL);
    }

    /**
     * Assigns roles to users, as {@link #assign} does, and sets what happens to an assignment whose
     * user does not exist. If the call fails with an error of the API, it assigns nothing.
     *
     * <p>With {@link MissingUserPolicy#IGNORE}, the call succeeds even if it skips assignments.
     * Compare the count in the report with the number of assignments. The report does not say which
     * ones were skipped, and does not tell them from those that existed already. The API still
     * creates the resource instances of skipped assignments, if they do not exist.
     *
     * <p>The client sends the request again after a server error or a lost reply. The count is that
     * of the last request, and leaves out what an earlier one assigned.
     *
     * @param assignments the assignments, at least one. One on a resource instance that does not
     *     exist needs the key of a tenant, because the API does not take an ID here.
     * @param missingUsers whether to fail, to skip the assignment or to create the user
     * @return how many assignments are new
     * @throws ConflictException if a resource instance is in another tenant
     * @throws ForbiddenException if there are more assignments than the API allows in one call, or
     *     the API key may not assign roles
     * @throws NotFoundException if there is no such role or tenant, no resource instance with the
     *     given ID, or no such user with {@link MissingUserPolicy#FAIL}
     * @throws PermitException if the call fails, for example with status 400 because there is no
     *     resource instance with the given key, and the assignment has no tenant
     */
    public BulkRoleAssignmentReport bulkAssign(
            List<RoleAssignmentCreate> assignments, MissingUserPolicy missingUsers) {
        String body =
                JsonOutput.write(
                        assignments,
                        JsonOutput.list(ModelAccess.codecs().encodeRoleAssignmentCreate()));
        Query query = new Query().add("missing_user_policy", missingUsers.value());
        return facts.call(
                Call.inScope(BULK_ASSIGN).withQuery(query).withBody(body),
                ModelAccess.codecs().decodeBulkRoleAssignmentReport());
    }

    /**
     * Removes roles from users. Assignments that do not exist are skipped, and the call still
     * succeeds. Compare the count in the report with the number of assignments. The report does not
     * say which ones were skipped.
     *
     * <p>An assignment on a resource instance is skipped only if the instance exists. If the tenant
     * of one assignment does not have the instance, for example because it was deleted, the call
     * throws {@link NotFoundException} and removes none of the roles. Deleting an instance also
     * removes the roles on it, so leave out assignments on deleted instances.
     *
     * <p>The client sends the request again after a server error or a lost reply. The report then
     * does not count what an earlier request removed.
     *
     * @param assignments the assignments, at least one
     * @return how many assignments were removed
     * @throws ForbiddenException if there are more assignments than the API allows in one call, or
     *     the API key may not remove roles
     * @throws NotFoundException if a resource instance does not exist in the tenant of its
     *     assignment. The call then removes nothing.
     * @throws PermitException if the call fails
     */
    public BulkRoleUnassignmentReport bulkUnassign(List<RoleAssignmentRemove> assignments) {
        String body =
                JsonOutput.write(
                        assignments,
                        JsonOutput.list(ModelAccess.codecs().encodeRoleAssignmentRemove()));
        return facts.call(
                Call.inScope(BULK_UNASSIGN).withBody(body),
                ModelAccess.codecs().decodeBulkRoleUnassignmentReport());
    }
}
