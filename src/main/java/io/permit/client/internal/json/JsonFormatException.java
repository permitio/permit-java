package io.permit.client.internal.json;

/** A reply does not have the expected JSON. The message names fields and never quotes the reply. */
public final class JsonFormatException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what is wrong, in the SDK's own words
     */
    public JsonFormatException(String message) {
        super(message);
    }
}
