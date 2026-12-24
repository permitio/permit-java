package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.AccessRequestListItem;
import io.permit.client.model.AccessRequestRead;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestReviewDeny;
import io.permit.client.model.AccessRequestUserCreate;

/**
 * The requests of users for access. The client uses its API key, and each method acts as the user
 * that it takes: the one who asks in {@link #create} and {@link #cancel}, and the reviewer in
 * {@link #approve} and {@link #deny}. Get it from {@link Permit#accessRequests()}. {@link
 * ElementsService} does the same as the logged-in user.
 *
 * <p>These methods throw an {@link UnauthorizedException} also if the user or the tenant does not
 * exist, or the user is not in the tenant.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/AccessRequestsExample.java">AccessRequestsExample</a>
 */
public final class AccessRequestsService {
    private static final Route LIST =
            new Route(
                    "list_access_requests",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant/{tenant_id}");
    private static final Route GET =
            new Route(
                    "get_access_request",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant"
                            + "/{tenant_id}/{access_request_id}");
    private static final Route CREATE =
            new Route(
                    "create_access_request",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant/{tenant_id}");
    private static final Route APPROVE =
            new Route(
                    "approve_access_request",
                    "PUT",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant"
                            + "/{tenant_id}/{access_request_id}/approve",
                    Resend.IF_REFUSED);
    private static final Route DENY =
            new Route(
                    "deny_access_request",
                    "PUT",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant"
                            + "/{tenant_id}/{access_request_id}/deny",
                    Resend.IF_REFUSED);
    private static final Route CANCEL =
            new Route(
                    "cancel_access_request",
                    "PUT",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant"
                            + "/{tenant_id}/{access_request_id}/cancel",
                    Resend.IF_REFUSED);
    private static final Route UPDATE_REVIEWER =
            new Route(
                    "update_access_request_reviewer",
                    "PATCH",
                    "/v2/facts/{proj_id}/{env_id}/access_requests/"
                            + "{elements_config_id}/user/{user_id}/tenant"
                            + "/{tenant_id}/{access_request_id}/reviewer");

    private final Caller api;

    AccessRequestsService(Caller api) {
        this.api = api;
    }

    /**
     * Returns one page of the access requests that a user can see.
     *
     * <p>A user with level 1 or 2 in the configuration sees the requests of other users too. A user
     * with level 3 sees only their own.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param options the filters and the page
     * @return the page
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws PermitException if the call fails
     */
    public Page<AccessRequestListItem> list(
            String config, String user, String tenant, AccessRequestListOptions options) {
        return api.list(
                Call.inScope(LIST, config, user, tenant).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeAccessRequestListItem());
    }

    /**
     * Reads the first page of the access requests that a user can see, as {@link #list(String,
     * String, String, AccessRequestListOptions)} does with the default options.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @return the page
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<AccessRequestListItem> list(String config, String user, String tenant) {
        return list(config, user, tenant, AccessRequestListOptions.builder().build());
    }

    /**
     * Returns all access requests that a user can see, as {@link #list} does, and that pass the
     * filters. Only reading them sends requests.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param options the filters and where to start
     * @return the access requests
     */
    public Paged<AccessRequestListItem> all(
            String config, String user, String tenant, AccessRequestListOptions options) {
        return api.all(
                Call.inScope(LIST, config, user, tenant).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeAccessRequestListItem());
    }

    /**
     * Returns all access requests that a user can see, as {@link #all(String, String, String,
     * AccessRequestListOptions)} does with the default options. Only reading them sends requests.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @return the access requests
     */
    public Paged<AccessRequestListItem> all(String config, String user, String tenant) {
        return all(config, user, tenant, AccessRequestListOptions.builder().build());
    }

    /**
     * Returns an access request. The API refuses this for a user who may not review it, also for
     * the one who made it. {@link #list} returns the requests of that user.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request the ID of the access request
     * @return the access request
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws PermitException if the call fails
     */
    public AccessRequestRead get(String config, String user, String tenant, String request) {
        return api.call(
                Call.inScope(GET, config, user, tenant, request),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Creates an access request for a user.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request what the user asks for
     * @return the access request
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws PermitException if the call fails
     */
    public AccessRequestRead create(
            String config, String user, String tenant, AccessRequestUserCreate request) {
        String body =
                JsonOutput.write(request, ModelAccess.codecs().encodeAccessRequestUserCreate());
        return api.call(
                Call.inScope(CREATE, config, user, tenant).withBody(body),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Approves an access request, which gives the user who made it the role that they asked for, in
     * the tenant or on the resource instance of the request. To give another role, first change the
     * request with {@link ElementsService#updateAccessRequestReviewer}.
     *
     * <p>A reviewer is a user with level 1 in the configuration, or with level 2 if the role of the
     * request is not itself at level 1. The API refuses reviewers of their own request, and a
     * request that is not pending.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request the ID of the access request
     * @param review what the reviewer says, without a role
     * @return the access request after the change
     * @throws IllegalArgumentException if the review has a role, or if a key is blank, is {@code .}
     *     or {@code ..}, also as a part between backslashes, or holds a character that a path
     *     cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead approve(
            String config, String user, String tenant, String request, AccessRequestReview review) {
        String body = approval(review);
        return api.call(
                Call.inScope(APPROVE, config, user, tenant, request).withBody(body),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Denies an access request. The users who can approve it can also deny it.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request the ID of the access request
     * @param review what the reviewer says
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead deny(
            String config,
            String user,
            String tenant,
            String request,
            AccessRequestReviewDeny review) {
        String body =
                JsonOutput.write(review, ModelAccess.codecs().encodeAccessRequestReviewDeny());
        return api.call(
                Call.inScope(DENY, config, user, tenant, request).withBody(body),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Cancels an access request. Only the user who made it can do this, while it is pending, and
     * the API refuses a user who may not manage users in the Elements configuration. For such a
     * user, use {@link ElementsService#cancelAccessRequest}.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request the ID of the access request
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead cancel(String config, String user, String tenant, String request) {
        return api.call(
                Call.inScope(CANCEL, config, user, tenant, request),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Changes the review of an access request.
     *
     * <p>The API has refused this call for every caller so far, so expect a {@link
     * ForbiddenException}.
     *
     * @param config the key or ID of the Elements configuration
     * @param user the key or ID of the user that the call acts as
     * @param tenant the key or ID of the tenant
     * @param request the ID of the access request
     * @param review what the reviewer says
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws UnauthorizedException if there is no such user or tenant, or the user is not in the
     *     tenant
     * @throws PermitException if the call fails
     */
    public AccessRequestRead updateReviewer(
            String config, String user, String tenant, String request, AccessRequestReview review) {
        String body = JsonOutput.write(review, ModelAccess.codecs().encodeAccessRequestReview());
        return api.call(
                Call.inScope(UPDATE_REVIEWER, config, user, tenant, request).withBody(body),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /** Returns the body of an approval. The API ignores a role in it, so this refuses one. */
    static String approval(AccessRequestReview review) {
        String body = JsonOutput.write(review, ModelAccess.codecs().encodeAccessRequestReview());
        if (JsonInput.parse(body, JsonInput::object).containsKey("role")) {
            throw new IllegalArgumentException(
                    "review has a role, and approving gives the role of the request. Change that"
                            + " first with permit.elements().updateAccessRequestReviewer.");
        }
        return body;
    }
}
