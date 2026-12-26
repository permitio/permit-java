package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.UserInviteApprove;
import io.permit.client.model.UserInviteCreate;
import io.permit.client.model.UserInviteRead;
import io.permit.client.model.UserInviteStatus;
import io.permit.client.model.UserInviteUpdate;
import io.permit.client.model.UserRead;

/**
 * The invites for people to become users with a role in a tenant.
 *
 * <p>Get this service from {@link Permit#userInvites()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/UserInvitesExample.java">UserInvitesExample</a>
 */
public final class UserInvitesService {
    private static final Route LIST =
            new Route("list_user_invites", "GET", "/v2/facts/{proj_id}/{env_id}/user_invites");
    private static final Route GET =
            new Route(
                    "get_user_invite",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/user_invites/{user_invite_id}");
    private static final Route CREATE =
            new Route("create_user_invite", "POST", "/v2/facts/{proj_id}/{env_id}/user_invites");
    private static final Route UPDATE =
            new Route(
                    "update_user_invite",
                    "PATCH",
                    "/v2/facts/{proj_id}/{env_id}/user_invites/{user_invite_id}");
    private static final Route DELETE =
            new Route(
                    "delete_user_invite",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/user_invites/{user_invite_id}");
    private static final Route APPROVE =
            new Route(
                    "approve_user_invite",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/user_invites/{user_invite_id}/approve");

    private final Caller api;

    UserInvitesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the user invites.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws NotFoundException if the options name a role or a tenant that does not exist
     * @throws PermitException if the call fails
     */
    public Page<UserInviteRead> list(UserInviteListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeUserInviteRead());
    }

    /**
     * Reads the first page of the user invites, as {@link #list(UserInviteListOptions)} does with
     * the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<UserInviteRead> list() {
        return list(UserInviteListOptions.builder().build());
    }

    /**
     * Returns all user invites that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the invites
     */
    public Paged<UserInviteRead> all(UserInviteListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeUserInviteRead());
    }

    /**
     * Returns all user invites, as {@link #all(UserInviteListOptions)} does with the default
     * options. Only reading them sends requests.
     *
     * @return the invites
     */
    public Paged<UserInviteRead> all() {
        return all(UserInviteListOptions.builder().build());
    }

    /**
     * Reads a user invite.
     *
     * @param invite the ID of the invite
     * @return the invite
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such invite
     * @throws PermitException if the call fails
     */
    public UserInviteRead get(String invite) {
        return api.call(Call.inScope(GET, invite), ModelAccess.codecs().decodeUserInviteRead());
    }

    /**
     * Creates a user invite. The API stores it and sends no email.
     *
     * @param invite the invite to create
     * @return the invite as the API stored it
     * @throws PermitException if the call fails
     */
    public UserInviteRead create(UserInviteCreate invite) {
        String body = JsonOutput.write(invite, ModelAccess.codecs().encodeUserInviteCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeUserInviteRead());
    }

    /**
     * Changes a user invite. The update needs the email, role, tenant and status, and must set or
     * clear the key, the names and the resource instance.
     *
     * <p>The API only stores a new status. With {@link UserInviteStatus#APPROVED}, the invite
     * counts as approved, but there is no user and no role assignment. Use {@link #approve}
     * instead.
     *
     * @param invite the ID of the invite
     * @param update the changes
     * @return the invite after the change
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such invite
     * @throws PermitException if the call fails
     */
    public UserInviteRead update(String invite, UserInviteUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeUserInviteUpdate());
        return api.call(
                Call.inScope(UPDATE, invite).withBody(body),
                ModelAccess.codecs().decodeUserInviteRead());
    }

    /**
     * Deletes a user invite.
     *
     * @param invite the ID of the invite
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such invite, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String invite) {
        api.run(Call.inScope(DELETE, invite));
    }

    /**
     * Approves a user invite. This creates the user, adds it to the tenant of the invite and
     * assigns it the role of the invite. If there is already a user with the key, the API uses that
     * user. If that user has another email or none, the API stores the email and the attributes of
     * the approval. If the user has the same email already, the API ignores the attributes without
     * an error. In that case, set them with {@link UsersService#update}.
     *
     * <p>The API refuses an invite that is approved already with status 400. The message of that
     * exception leaves out what the API says, because it can hold an email address. {@link
     * PermitApiException#detail()} has it.
     *
     * @param invite the ID of the invite
     * @param approval the key of the user, and the email, which must be that of the invite
     * @return the user, without the role that this call assigned. {@link UsersService#get} returns
     *     the user with it. For a role on a resource instance, use {@link
     *     UsersService#getAssignedRoles(String)}.
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such invite
     * @throws PermitException if the call fails
     */
    public UserRead approve(String invite, UserInviteApprove approval) {
        String body = JsonOutput.write(approval, ModelAccess.codecs().encodeUserInviteApprove());
        return api.call(
                Call.inScope(APPROVE, invite).withBody(body),
                ModelAccess.codecs().decodeUserRead());
    }
}
