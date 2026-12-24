package io.permit.client;

import org.jspecify.annotations.Nullable;

/**
 * The Permit API or the PDP did not give a complete reply. The message names the address and says
 * what to check. The server may still have carried out the request.
 */
public class PermitConnectionException extends PermitException {
    private static final long serialVersionUID = 1L;

    PermitConnectionException(String operation, String message, @Nullable Throwable cause) {
        super(operation, message, cause);
    }
}
