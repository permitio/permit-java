package io.permit.client;

/** What the PDP container does if a change does not reach it within the wait. */
public enum SyncPolicy {
    /** Answers with the result of the write, as if there was no wait. */
    IGNORE("ignore"),

    /**
     * Answers with status 424, which throws a {@link PermitApiException}. Permit has made the
     * change.
     */
    FAIL("fail");

    private final String header;

    SyncPolicy(String header) {
        this.header = header;
    }

    /** Returns the value of the header. */
    String header() {
        return header;
    }
}
