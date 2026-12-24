package io.permit.client;

/** The API key does not allow the operation (status 403). */
public final class ForbiddenException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    ForbiddenException(Reply reply) {
        super(reply);
    }
}
