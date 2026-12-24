package io.permit.client;

/** The object does not exist (status 404). */
public final class NotFoundException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    NotFoundException(Reply reply) {
        super(reply);
    }
}
