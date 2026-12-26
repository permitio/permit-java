package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;
import io.permit.client.model.UserRoleCreate;
import io.permit.client.model.UserRoleRemove;
import io.permit.client.model.UserUpdate;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * The users of an environment, and their roles. A method that acts on one user takes the key or the
 * ID of the user. To list or change the roles of several users, see {@link RoleAssignmentsService}.
 *
 * <p>Get this service from {@link Permit#users()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/UsersExample.java">UsersExample</a>
 */
public final class UsersService {
    private static final Route LIST =
            new Route("list_users", "GET", "/v2/facts/{proj_id}/{env_id}/users");
    private static final Route GET =
            new Route("get_user", "GET", "/v2/facts/{proj_id}/{env_id}/users/{user_id}");
    private static final Route CREATE =
            new Route("create_user", "POST", "/v2/facts/{proj_id}/{env_id}/users");
    private static final Route UPDATE =
            new Route("update_user", "PATCH", "/v2/facts/{proj_id}/{env_id}/users/{user_id}");
    // Two calls that create the same user at once can conflict, and the second try then updates it.
    private static final Route SYNC =
            new Route(
                    "replace_user",
                    "PUT",
                    "/v2/facts/{proj_id}/{env_id}/users/{user_id}",
                    Resend.IF_FAILED_OR_CONFLICT);
    private static final Route DELETE =
            new Route("delete_user", "DELETE", "/v2/facts/{proj_id}/{env_id}/users/{user_id}");
    private static final Route ASSIGN_ROLE =
            new Route(
                    "assign_role_to_user",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/users/{user_id}/roles",
                    Resend.IF_FAILED);
    private static final Route UNASSIGN_ROLE =
            new Route(
                    "unassign_role_from_user",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/users/{user_id}/roles");
    private static final Route BULK_CREATE =
            new Route("bulk_create_users", "POST", "/v2/facts/{proj_id}/{env_id}/bulk/users");
    private static final Route BULK_REPLACE =
            new Route("bulk_replace_users", "PUT", "/v2/facts/{proj_id}/{env_id}/bulk/users");
    private static final Route BULK_DELETE =
            new Route("bulk_delete_users", "DELETE", "/v2/facts/{proj_id}/{env_id}/bulk/users");

    /** The status of a sync that created the user. An update has status 200. */
    private static final int CREATED = 201;

    private final Facts facts;
    private final Caller api;

    UsersService(Facts facts, Caller api) {
        this.facts = facts;
        this.api = api;
    }

    /**
     * Returns a copy of this service for {@link #create}, {@link #update}, {@link #sync}, {@link
     * #assignRole} and {@link #unassignRole}, for which the PDP container waits until the change
     * reaches it. The other methods of the copy throw {@link IllegalStateException}, except {@code
     * getAssignedRoles}, which does not use the PDP. This service does not change.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public UsersService waitForSync(Duration timeout) {
        return new UsersService(facts.waitForSync(new SyncWait(timeout, null)), api);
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
    public UsersService waitForSync(Duration timeout, SyncPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new UsersService(facts.waitForSync(new SyncWait(timeout, policy)), api);
    }

    /**
     * Reads one page of the users.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<UserRead> list(UserListOptions options) {
        return facts.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Reads the first page of the users, as {@link #list(UserListOptions)} does with the default
     * options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<UserRead> list() {
        return list(UserListOptions.builder().build());
    }

    /**
     * Returns all users that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the users
     */
    public Paged<UserRead> all(UserListOptions options) {
        return facts.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Returns all users, as {@link #all(UserListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the users
     */
    public Paged<UserRead> all() {
        return all(UserListOptions.builder().build());
    }

    /**
     * Reads a user.
     *
     * @param user the key or ID of the user
     * @return the user
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such user
     * @throws PermitException if the call fails
     */
    public UserRead get(String user) {
        return facts.call(Call.inScope(GET, user), ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Creates a user, with the role assignments that it has. This call can wait, see {@link
     * #waitForSync(Duration)}. The wait is for the user. A role can reach the PDP later, such as
     * one on a resource instance. To wait for a role, use {@link #assignRole}.
     *
     * @param user the user to create
     * @return the user as the API stored it
     * @throws ConflictException if there is already a user with this key, or a role assignment
     *     names a resource instance that is in another tenant
     * @throws NotFoundException if a role assignment names a role, a tenant or a resource that does
     *     not exist
     * @throws PermitException if the call fails
     */
    public UserRead create(UserCreate user) {
        String body = JsonOutput.write(user, ModelAccess.codecs().encodeUserCreate());
        return facts.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Changes a user. Fields that the update leaves out stay as they are, and new attributes
     * replace all old ones. This call can wait, see {@link #waitForSync(Duration)}.
     *
     * @param user the key or ID of the user
     * @param update the changes
     * @return the user after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such user
     * @throws PermitException if the call fails
     */
    public UserRead update(String user, UserUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeUserUpdate());
        return facts.call(
                Call.inScope(UPDATE, user).withBody(body), ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Creates a user, or updates the one with the same key. Use this when a user logs in, for
     * example. This call can wait, see {@link #waitForSync(Duration)}. The wait is for the user. A
     * role can reach the PDP later, such as one on a resource instance. To wait for a role, use
     * {@link #assignRole}.
     *
     * <p>Fields of an existing user that the new definition leaves out stay as they are, and new
     * attributes replace all old ones. The role assignments of the definition are added to those
     * that the user has. This never removes a role, see {@link #unassignRole}.
     *
     * @param user the user to create or update
     * @return the user after the change, and whether it is new. After a lost reply or a conflict,
     *     it can count as not new although this call created it, see {@link
     *     UserSyncResult#created}.
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if a role assignment names a resource instance that is in another
     *     tenant
     * @throws NotFoundException if a role assignment names a role, a tenant or a resource that does
     *     not exist
     * @throws PermitException if the call fails
     */
    public UserSyncResult sync(UserCreate user) {
        String body = JsonOutput.write(user, ModelAccess.codecs().encodeUserCreate());
        String key = JsonInput.parse(body, UsersService::readKey);
        Caller.Answer<UserRead> answer =
                facts.callWithStatus(
                        Call.inScope(SYNC, key).withBody(body),
                        ModelAccess.codecs().decodeUserRead());
        return new UserSyncResult(answer.value(), answer.status() == CREATED);
    }

    /**
     * Deletes a user with everything that belongs to it, such as its role assignments.
     *
     * @param user the key or ID of the user
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such user, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String user) {
        facts.run(Call.inScope(DELETE, user));
    }

    /**
     * Assigns a role to a user, or returns the assignment that exists already. It needs a tenant, a
     * resource instance or both. With both, a resource instance that does not exist is created in
     * the tenant, unless it is given by its ID. This call can wait, see {@link
     * #waitForSync(Duration)}.
     *
     * @param user the key or ID of the user
     * @param role the role, and where the user gets it
     * @return the assignment as the API stored it
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the resource instance is in another tenant, or if another call
     *     for the same assignment runs at the same moment
     * @throws NotFoundException if there is no such user, role, tenant or resource instance
     * @throws PermitException if the call fails
     */
    public RoleAssignmentRead assignRole(String user, UserRoleCreate role) {
        String body = JsonOutput.write(role, ModelAccess.codecs().encodeUserRoleCreate());
        return facts.call(
                RoleAssignmentsService.assigning(ASSIGN_ROLE, body, user),
                ModelAccess.codecs().decodeRoleAssignmentRead());
    }

    /**
     * Removes a role from a user. This call can wait, see {@link #waitForSync(Duration)}.
     *
     * @param user the key or ID of the user
     * @param role the role, and where the user has it
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if the user does not have this role there, for example because an
     *     earlier attempt of this call removed it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void unassignRole(String user, UserRoleRemove role) {
        String body = JsonOutput.write(role, ModelAccess.codecs().encodeUserRoleRemove());
        facts.run(Call.inScope(UNASSIGN_ROLE, user).withBody(body));
    }

    /**
     * Returns the role assignments of a user in all tenants, with those on resource instances. Only
     * reading them sends requests.
     *
     * <p>This always asks the Permit API, even with {@link Permit.Builder#factsViaPdp}, which the
     * other methods of this service follow. To read them through the PDP, use {@link
     * RoleAssignmentsService#all}.
     *
     * @param user the key or ID of the user
     * @return the assignments, none if there is no such user
     * @throws IllegalArgumentException if the user is blank
     */
    public Paged<RoleAssignmentRead> getAssignedRoles(String user) {
        return assignedRoles(
                RoleAssignmentListOptions.builder()
                        .users(List.of(Arguments.notBlank("user", user)))
                        .build());
    }

    /**
     * Returns the role assignments of a user in one tenant, with those on resource instances. Only
     * reading them sends requests. Like {@link #getAssignedRoles(String)}, this always asks the
     * Permit API.
     *
     * @param user the key or ID of the user
     * @param tenant the key or ID of the tenant
     * @return the assignments, none if there is no such user or tenant
     * @throws IllegalArgumentException if the user or the tenant is blank
     */
    public Paged<RoleAssignmentRead> getAssignedRoles(String user, String tenant) {
        return assignedRoles(
                RoleAssignmentListOptions.builder()
                        .users(List.of(Arguments.notBlank("user", user)))
                        .tenants(List.of(Arguments.notBlank("tenant", tenant)))
                        .build());
    }

    /**
     * Creates users, as {@link #create} does. If the call fails with an error of the API, for
     * example because one user exists already, it creates none of them.
     *
     * @param users the users, at least one
     * @throws ConflictException if there is already a user with one of the keys, or a role
     *     assignment names a resource instance that is in another tenant
     * @throws ForbiddenException if there are more users than the API allows in one call, or the
     *     API key may not create users
     * @throws NotFoundException if a role assignment names a role, a tenant or a resource that does
     *     not exist
     * @throws PermitException if the call fails
     */
    public void bulkCreate(List<UserCreate> users) {
        String body = JsonOutput.write(users, ModelAccess.codecs().encodeUserCreateBulkOperation());
        facts.run(Call.inScope(BULK_CREATE).withBody(body));
    }

    /**
     * Creates each user that does not exist, and updates each one that does, as {@link #sync} does.
     * Fields that a definition leaves out stay as they are, and no role is removed. If the call
     * fails with an error of the API, it changes nothing.
     *
     * @param users the users, at least one, each key once
     * @throws ConflictException if a role assignment names a resource instance that is in another
     *     tenant
     * @throws ForbiddenException if there are more users or role assignments than the API allows in
     *     one call, or the API key may not update users
     * @throws NotFoundException if a role assignment names a role, a tenant or a resource that does
     *     not exist
     * @throws PermitException if the call fails
     */
    public void bulkReplace(List<UserCreate> users) {
        String body =
                JsonOutput.write(users, ModelAccess.codecs().encodeUserReplaceBulkOperation());
        facts.run(Call.inScope(BULK_REPLACE).withBody(body));
    }

    /**
     * Deletes users with everything that belongs to them, such as their role assignments. Users
     * that do not exist are skipped, and the API does not say which or how many those were.
     *
     * @param users the keys or IDs of the users, at least one
     * @throws ForbiddenException if there are more users than the API allows in one call, or the
     *     API key may not delete users
     * @throws PermitException if the call fails
     */
    public void bulkDelete(List<String> users) {
        String body = JsonOutput.write(users, ModelAccess.codecs().encodeUserDeleteBulkOperation());
        facts.run(Call.inScope(BULK_DELETE).withBody(body));
    }

    private Paged<RoleAssignmentRead> assignedRoles(RoleAssignmentListOptions options) {
        return api.all(
                Call.inScope(RoleAssignmentsService.LIST).withQuery(options.filters()),
                RoleAssignmentsService.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeRoleAssignmentRead());
    }

    /** Reads the key of a user from the JSON to send, because the model does not give it. */
    private static String readKey(JsonInput in) {
        return JsonInput.field("UserCreate", "key", JsonInput::string).decode(in);
    }
}
