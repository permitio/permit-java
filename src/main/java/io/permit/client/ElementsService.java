package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.AccessRequestListItem;
import io.permit.client.model.AccessRequestRead;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestReviewDeny;
import io.permit.client.model.AccessRequestUserCreate;
import io.permit.client.model.ElementsLogin;
import io.permit.client.model.OperationApprovalListItem;
import io.permit.client.model.OperationApprovalRead;
import io.permit.client.model.OperationApprovalReview;
import io.permit.client.model.OperationApprovalUserCreate;
import io.permit.client.model.Secret;

import java.util.Objects;

/**
 * Permit Elements, the embedded user interfaces. Get it from {@link Permit#elements()}.
 *
 * <p>{@link #loginAs} uses the API key. The other methods act as the logged-in user: they send the
 * token of that user in place of the API key, and the client does not keep it. If they throw an
 * {@link UnauthorizedException}, the token is not valid or no longer valid, so log the user in
 * again.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release. This does
 * not apply to {@link #loginAs}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ElementsExample.java">ElementsExample</a>
 */
public final class ElementsService {
    private static final Route LOGIN_AS =
            new Route("elements_login_as", "POST", "/v2/auth/elements_login_as");
    private static final Route LIST_ACCESS =
            new Route(
                    "list_elements_access_requests",
                    "GET",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests");
    private static final Route GET_ACCESS =
            new Route(
                    "get_elements_access_request",
                    "GET",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests/{access_request_id}");
    private static final Route CREATE_ACCESS =
            new Route(
                    "create_elements_access_request",
                    "POST",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests");
    private static final Route APPROVE_ACCESS =
            new Route(
                    "approve_elements_access_request",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests/{access_request_id}/approve",
                    Resend.IF_REFUSED);
    private static final Route DENY_ACCESS =
            new Route(
                    "deny_elements_access_request",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests/{access_request_id}/deny",
                    Resend.IF_REFUSED);
    private static final Route CANCEL_ACCESS =
            new Route(
                    "cancel_elements_access_request",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests/{access_request_id}/cancel",
                    Resend.IF_REFUSED);
    private static final Route UPDATE_ACCESS_REVIEWER =
            new Route(
                    "update_elements_access_request_reviewer",
                    "PATCH",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/access_requests/{access_request_id}/reviewer");
    private static final Route LIST_APPROVALS =
            new Route(
                    "list_operation_approvals",
                    "GET",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/operation_approval");
    private static final Route GET_APPROVAL =
            new Route(
                    "get_operation_approval",
                    "GET",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/operation_approval/{operation_approval_id}");
    private static final Route CREATE_APPROVAL =
            new Route(
                    "create_operation_approval",
                    "POST",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/operation_approval");
    private static final Route APPROVE_APPROVAL =
            new Route(
                    "approve_operation_approval",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/operation_approval"
                            + "/{operation_approval_id}/approve",
                    Resend.IF_REFUSED);
    private static final Route DENY_APPROVAL =
            new Route(
                    "deny_operation_approval",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                        + "{elements_config_id}/operation_approval/{operation_approval_id}/deny",
                    Resend.IF_REFUSED);
    private static final Route CANCEL_APPROVAL =
            new Route(
                    "cancel_operation_approval",
                    "PUT",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                        + "{elements_config_id}/operation_approval/{operation_approval_id}/cancel",
                    Resend.IF_REFUSED);
    private static final Route UPDATE_APPROVAL_REVIEWER =
            new Route(
                    "update_operation_approval_reviewer",
                    "PATCH",
                    "/v2/elements/{proj_id}/{env_id}/config/"
                            + "{elements_config_id}/operation_approval"
                            + "/{operation_approval_id}/reviewer");

    private final Caller api;

    ElementsService(Caller api) {
        this.api = api;
    }

    /**
     * Logs a user in to Permit Elements, in one tenant. The environment is the one that the API key
     * belongs to; {@link Permit#withScope} does not change it. The key must belong to an
     * environment and have write or admin access.
     *
     * <p>The URL and the tokens of the reply log the user in, so do not log them.
     *
     * <p>What your login route returns to the browser depends on the login method there. For {@code
     * cookie}, redirect to the URL. For {@code bearer} and {@code header}, return the JSON object
     * {@code {"url": "..."}} with the URL. For {@code supportsPrivateBrowser}, return the same
     * object with the {@code elementsToken} as the {@code url}.
     *
     * <p>A login that the API refuses does not throw. The reply has {@code error} and {@code
     * errorCode} set and no token, so check them before you use the URL.
     *
     * @param user the key or ID of the user
     * @param tenant the key or ID of the tenant that the user can see
     * @return the URL to send the user to, and the tokens of the session
     * @throws PermitApiException if the API answers with an error status
     * @throws PermitException if the call fails in another way
     */
    public ElementsLogin loginAs(String user, String tenant) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(tenant, "tenant");
        String body =
                JsonOutput.write(
                        user,
                        (out, value) -> {
                            out.beginObject();
                            out.field("tenant_id", tenant, JsonOutput::string);
                            out.field("user_id", value, JsonOutput::string);
                            out.endObject();
                        });
        return api.call(
                Call.of(LOGIN_AS).withBody(body), ModelAccess.codecs().decodeElementsLogin());
    }

    /**
     * Returns one page of the access requests that the user can see.
     *
     * <p>A user with level 1 or 2 in the configuration sees the requests of other users too. A user
     * with level 3 sees only their own.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param options the filters and the page
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<AccessRequestListItem> listAccessRequests(
            String config, Secret elementsToken, ElementsAccessRequestListOptions options) {
        Call call = Call.inScope(LIST_ACCESS, config).withQuery(options.query());
        return api.list(
                asUser(call, elementsToken),
                options.page(),
                ModelAccess.codecs().decodeAccessRequestListItem());
    }

    /**
     * Reads the first page of the access requests that the user can see, as {@link
     * #listAccessRequests(String, Secret, ElementsAccessRequestListOptions)} does with the default
     * options.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<AccessRequestListItem> listAccessRequests(String config, Secret elementsToken) {
        return listAccessRequests(
                config, elementsToken, ElementsAccessRequestListOptions.builder().build());
    }

    /**
     * Returns all access requests that the user can see and that pass the filters. Only reading
     * them sends requests.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param options the filters and where to start
     * @return the access requests
     */
    public Paged<AccessRequestListItem> allAccessRequests(
            String config, Secret elementsToken, ElementsAccessRequestListOptions options) {
        Call call = Call.inScope(LIST_ACCESS, config).withQuery(options.query());
        return api.all(
                asUser(call, elementsToken),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeAccessRequestListItem());
    }

    /**
     * Returns all access requests that the user can see, as {@link #allAccessRequests(String,
     * Secret, ElementsAccessRequestListOptions)} does with the default options. Only reading them
     * sends requests.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @return the access requests
     */
    public Paged<AccessRequestListItem> allAccessRequests(String config, Secret elementsToken) {
        return allAccessRequests(
                config, elementsToken, ElementsAccessRequestListOptions.builder().build());
    }

    /**
     * Returns an access request. The API refuses this for a user who may not review it, also for
     * the one who made it. {@link #listAccessRequests} returns the requests of that user.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request the ID of the access request
     * @return the access request
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public AccessRequestRead getAccessRequest(String config, Secret elementsToken, String request) {
        return api.call(
                asUser(Call.inScope(GET_ACCESS, config, request), elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Creates an access request for the user.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request what the user asks for
     * @return the access request
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public AccessRequestRead createAccessRequest(
            String config, Secret elementsToken, AccessRequestUserCreate request) {
        String body =
                JsonOutput.write(request, ModelAccess.codecs().encodeAccessRequestUserCreate());
        return api.call(
                asUser(Call.inScope(CREATE_ACCESS, config).withBody(body), elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Approves an access request, which gives the user who made it the role that they asked for, in
     * the tenant or on the resource instance of the request. To give another role, first change the
     * request with {@link #updateAccessRequestReviewer}.
     *
     * <p>A reviewer is a user with level 1 in the configuration, or with level 2 if the role of the
     * request is not itself at level 1. The API refuses reviewers of their own request, and a
     * request that is not pending.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request the ID of the access request
     * @param review what the reviewer says, without a role
     * @return the access request after the change
     * @throws IllegalArgumentException if the review has a role, or if a key is blank, is {@code .}
     *     or {@code ..}, also as a part between backslashes, or holds a character that a path
     *     cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead approveAccessRequest(
            String config, Secret elementsToken, String request, AccessRequestReview review) {
        String body = AccessRequestsService.approval(review);
        return api.call(
                asUser(Call.inScope(APPROVE_ACCESS, config, request).withBody(body), elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Denies an access request. The users who can approve it can also deny it.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request the ID of the access request
     * @param review what the reviewer says
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead denyAccessRequest(
            String config, Secret elementsToken, String request, AccessRequestReviewDeny review) {
        String body =
                JsonOutput.write(review, ModelAccess.codecs().encodeAccessRequestReviewDeny());
        return api.call(
                asUser(Call.inScope(DENY_ACCESS, config, request).withBody(body), elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Cancels an access request. Only the user who made it can do this, while it is pending.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request the ID of the access request
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead cancelAccessRequest(
            String config, Secret elementsToken, String request) {
        return api.call(
                asUser(Call.inScope(CANCEL_ACCESS, config, request), elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Changes the comment of a pending access request, and the role that it asks for. If the review
     * has a role, {@link #approveAccessRequest} then gives that role. Only a user who can approve
     * the request with that role can do this.
     *
     * <p>A review without a comment removes the earlier comment, here and when the request is
     * approved or denied. After a change of the role, {@link AccessRequestsService#list} no longer
     * returns the request, and approving it does not call the webhook of the configuration. {@link
     * #listAccessRequests} still returns it.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param request the ID of the access request
     * @param review what the reviewer says
     * @return the access request after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public AccessRequestRead updateAccessRequestReviewer(
            String config, Secret elementsToken, String request, AccessRequestReview review) {
        String body = JsonOutput.write(review, ModelAccess.codecs().encodeAccessRequestReview());
        return api.call(
                asUser(
                        Call.inScope(UPDATE_ACCESS_REVIEWER, config, request).withBody(body),
                        elementsToken),
                ModelAccess.codecs().decodeAccessRequestRead());
    }

    /**
     * Returns one page of the operation approvals that the user can review, in the tenant that they
     * logged in to. It leaves out what the user asked for, unless they can review it too.
     *
     * <p>There is no method that reads all pages, because a page can be empty before the last one.
     * To read them all, set {@link ListOptions.Builder#perPage}, and read the next page while the
     * number of the page times {@code perPage} is less than {@link Page#totalCount()}.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param options the filters and the page
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<OperationApprovalListItem> listOperationApprovals(
            String config, Secret elementsToken, OperationApprovalListOptions options) {
        Call call = Call.inScope(LIST_APPROVALS, config).withQuery(options.query());
        return api.list(
                asUser(call, elementsToken),
                options.page(),
                ModelAccess.codecs().decodeOperationApprovalListItem());
    }

    /**
     * Reads the first page of the operation approvals that the user can review, as {@link
     * #listOperationApprovals(String, Secret, OperationApprovalListOptions)} does with the default
     * options.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<OperationApprovalListItem> listOperationApprovals(
            String config, Secret elementsToken) {
        return listOperationApprovals(
                config, elementsToken, OperationApprovalListOptions.builder().build());
    }

    /**
     * Returns an operation approval, to the user who asked for it or to a reviewer.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval the ID of the operation approval
     * @return the operation approval
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead getOperationApproval(
            String config, Secret elementsToken, String approval) {
        return api.call(
                asUser(Call.inScope(GET_APPROVAL, config, approval), elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    /**
     * Creates an operation approval for the user. If the resource instance does not exist, the API
     * creates it, with a random key if the details name no instance.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval what the user asks for
     * @return the operation approval
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead createOperationApproval(
            String config, Secret elementsToken, OperationApprovalUserCreate approval) {
        String body =
                JsonOutput.write(
                        approval, ModelAccess.codecs().encodeOperationApprovalUserCreate());
        return api.call(
                asUser(Call.inScope(CREATE_APPROVAL, config).withBody(body), elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    /**
     * Approves an operation approval. This gives the user who asked for it the role {@code
     * _Approved_} on the resource instance, and they keep it until it is unassigned.
     *
     * <p>A reviewer is a user with the role {@code _Reviewer_} on the resource instance. The API
     * refuses reviewers of their own request, and a request that is not pending.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval the ID of the operation approval
     * @param review what the reviewer says
     * @return the operation approval after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead approveOperationApproval(
            String config, Secret elementsToken, String approval, OperationApprovalReview review) {
        String body =
                JsonOutput.write(review, ModelAccess.codecs().encodeOperationApprovalReview());
        return api.call(
                asUser(
                        Call.inScope(APPROVE_APPROVAL, config, approval).withBody(body),
                        elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    /**
     * Denies an operation approval. The users who can approve it can also deny it.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval the ID of the operation approval
     * @param review what the reviewer says
     * @return the operation approval after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead denyOperationApproval(
            String config, Secret elementsToken, String approval, OperationApprovalReview review) {
        String body =
                JsonOutput.write(review, ModelAccess.codecs().encodeOperationApprovalReview());
        return api.call(
                asUser(Call.inScope(DENY_APPROVAL, config, approval).withBody(body), elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    /**
     * Cancels an operation approval. Only the user who asked for it can do this, while it is
     * pending.
     *
     * <p>After a {@link PermitConnectionException} or a {@link ServerException} the server may have
     * done it. The client does not send the request again, so read the status first.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval the ID of the operation approval
     * @return the operation approval after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead cancelOperationApproval(
            String config, Secret elementsToken, String approval) {
        return api.call(
                asUser(Call.inScope(CANCEL_APPROVAL, config, approval), elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    /**
     * Changes the comment of a pending operation approval. Only a reviewer can do this.
     *
     * @param config the key or ID of the Elements configuration
     * @param elementsToken the {@code elementsToken} of the user's {@link #loginAs} reply
     * @param approval the ID of the operation approval
     * @param review what the reviewer says
     * @return the operation approval after the change
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the user may not do this, or the request is not pending
     * @throws PermitException if the call fails
     */
    public OperationApprovalRead updateOperationApprovalReviewer(
            String config, Secret elementsToken, String approval, OperationApprovalReview review) {
        String body =
                JsonOutput.write(review, ModelAccess.codecs().encodeOperationApprovalReview());
        return api.call(
                asUser(
                        Call.inScope(UPDATE_APPROVAL_REVIEWER, config, approval).withBody(body),
                        elementsToken),
                ModelAccess.codecs().decodeOperationApprovalRead());
    }

    private static Call asUser(Call call, Secret elementsToken) {
        Objects.requireNonNull(elementsToken, "elementsToken");
        return call.withBearer("elementsToken", elementsToken.reveal());
    }
}
