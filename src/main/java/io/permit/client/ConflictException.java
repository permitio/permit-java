package io.permit.client;

/** The object already exists, or the request conflicts with another object (status 409). */
public final class ConflictException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    ConflictException(Reply reply) {
        super(reply);
    }
}
