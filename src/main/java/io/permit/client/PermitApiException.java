package io.permit.client;

import org.jspecify.annotations.Nullable;

/**
 * An error reply from the Permit API or a PDP. Common statuses have their own subclass, such as
 * {@link NotFoundException}.
 */
public class PermitApiException extends PermitException {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final @Nullable String code;
    private final @Nullable String detail;
    private final @Nullable String requestId;

    @SuppressWarnings("serial") // The maps, lists, texts and numbers of JSON are serializable.
    private final @Nullable Object additionalInfo;

    PermitApiException(Reply reply) {
        super(reply.operation(), reply.summary(), null);
        this.status = reply.status();
        this.code = reply.code();
        this.detail = reply.detail();
        this.requestId = reply.requestId();
        this.additionalInfo = reply.additionalInfo();
    }

    /**
     * Returns the HTTP status.
     *
     * @return the status, such as 404
     */
    public final int status() {
        return status;
    }

    /**
     * Returns the API's error code.
     *
     * @return the code, such as {@code NOT_FOUND}, or null if the reply has none
     */
    public final @Nullable String code() {
        return code;
    }

    /**
     * Returns the API's description of the error. It is made safe for a log: credentials are
     * removed, line breaks become spaces, and a long text is cut after about 1000 characters.
     *
     * <p>With status 400 from {@link UserInvitesService#approve}, this and {@link
     * #additionalInfo()} can hold the email address of a person, so do not log them. The message of
     * this exception leaves the description out then.
     *
     * @return the description, or null if the reply has none
     */
    public final @Nullable String detail() {
        return detail;
    }

    /**
     * Returns the ID that Permit support can find the request by.
     *
     * @return the request ID, or null if the reply has none
     */
    public final @Nullable String requestId() {
        return requestId;
    }

    /**
     * Returns the details that the API adds to some errors, such as the reports of a condition set
     * that it refuses. The message of this exception has only the text and the place of each such
     * report and none of the other details, because they can repeat what the request held.
     *
     * <p>The form depends on the error, and a later version of the API can change it. The value is
     * a {@link String}, a {@link Boolean}, a {@link Long}, a {@link java.math.BigInteger}, a {@link
     * java.math.BigDecimal}, a {@link java.util.List} or a {@link java.util.Map} with {@link
     * String} keys, which hold such values or null. The lists and maps cannot be changed.
     *
     * <p>Each text in it is made safe as {@link #detail()} is. Of a value with more than about
     * 64,000 characters, the last list items and map entries are left out. A list or map that is
     * more than 50 levels deep is the text {@code ...} instead.
     *
     * @return the details, or null if the reply has none or its body cannot be read
     */
    public final @Nullable Object additionalInfo() {
        return additionalInfo;
    }

    /**
     * What a public exception keeps of an error reply, cleaned of credentials.
     *
     * @param isPrivate whether the detail can hold personal data, so that the message leaves it out
     */
    record Reply(
            String operation,
            int status,
            @Nullable String code,
            @Nullable String detail,
            @Nullable String requestId,
            @Nullable Object additionalInfo,
            @Nullable String hint,
            boolean isPrivate) {
        String summary() {
            StringBuilder text = new StringBuilder("status ").append(status);
            if (code != null) text.append(' ').append(code);
            if (detail != null && !isPrivate) text.append(": ").append(detail);
            if (requestId != null) text.append(" (request ").append(requestId).append(')');
            if (hint != null) text.append(". ").append(hint);
            return text.toString();
        }
    }
}
