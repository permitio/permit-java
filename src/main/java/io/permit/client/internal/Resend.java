package io.permit.client.internal;

/** When the SDK can send a request again without doing the operation twice. */
public enum Resend {
    /** Never, because a second request does something new, such as rotating a key again. */
    NEVER(false, false, false),

    /** Only if the server refused the request with status 429. This is the rule for a create. */
    IF_REFUSED(true, false, false),

    /**
     * Also after status 500, 502, 503 or 504, or without a complete reply. After such a failure
     * also after status 409, because the server can still be at work on the earlier request.
     */
    IF_FAILED(true, true, false),

    /** Also after status 409, for an operation that a concurrent request can disturb. */
    IF_FAILED_OR_CONFLICT(true, true, true);

    private final boolean refused;
    private final boolean failed;
    private final boolean conflict;

    Resend(boolean refused, boolean failed, boolean conflict) {
        this.refused = refused;
        this.failed = failed;
        this.conflict = conflict;
    }

    static Resend of(String method) {
        return switch (method) {
            case "GET", "PUT", "DELETE" -> IF_FAILED;
            default -> IF_REFUSED;
        };
    }

    /**
     * Returns whether to send a request again after a reply.
     *
     * @param status the status of the reply
     * @param unclear whether the server may have acted on an earlier request of the same call
     */
    boolean afterStatus(int status, boolean unclear) {
        return switch (status) {
            case 409 -> conflict || (failed && unclear);
            case 429 -> refused;
            case 500, 502, 503, 504 -> failed;
            default -> false;
        };
    }

    boolean withoutReply() {
        return failed;
    }
}
