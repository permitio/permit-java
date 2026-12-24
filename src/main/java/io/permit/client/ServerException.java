package io.permit.client;

/** The Permit API or the PDP failed (status 500 to 599). */
public final class ServerException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    ServerException(Reply reply) {
        super(reply);
    }
}
