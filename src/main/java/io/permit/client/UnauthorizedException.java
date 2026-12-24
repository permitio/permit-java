package io.permit.client;

/**
 * The credential of the call was not accepted (status 401). This is the API key, or in {@link
 * ElementsService} the token of the logged-in user. In {@link AccessRequestsService} it can also
 * mean that the user or the tenant of the call does not exist, or that the user is not in the
 * tenant.
 */
public final class UnauthorizedException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    UnauthorizedException(Reply reply) {
        super(reply);
    }
}
