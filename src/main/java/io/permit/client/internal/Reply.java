package io.permit.client.internal;

import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;

import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;

/** A complete reply. It has no headers, and its text form has no body. */
public final class Reply {
    private final int status;
    private final LimitedBody body;
    private final @Nullable String requestId;
    private final @Nullable String retryAfter;
    private final boolean afterUnclearFailure;

    Reply(int status, LimitedBody body, @Nullable String requestId, @Nullable String retryAfter) {
        this(status, body, requestId, retryAfter, false);
    }

    private Reply(
            int status,
            LimitedBody body,
            @Nullable String requestId,
            @Nullable String retryAfter,
            boolean afterUnclearFailure) {
        this.status = status;
        this.body = body;
        this.requestId = requestId;
        this.retryAfter = retryAfter;
        this.afterUnclearFailure = afterUnclearFailure;
    }

    /** Returns this reply as one for which {@link #isAfterUnclearFailure} is true. */
    Reply afterUnclearFailure() {
        return new Reply(status, body, requestId, retryAfter, true);
    }

    /**
     * Returns whether the server may have acted on an earlier request of the same call: it answered
     * that one with status 500, 502, 503 or 504, or the reply was lost.
     *
     * @return whether this can be the reply to a repeated request
     */
    public boolean isAfterUnclearFailure() {
        return afterUnclearFailure;
    }

    /**
     * Returns the HTTP status.
     *
     * @return the status
     */
    public int status() {
        return status;
    }

    /**
     * Returns whether the status is in 200 to 299.
     *
     * @return whether the server accepted the request
     */
    public boolean isSuccess() {
        return isSuccess(status);
    }

    static boolean isSuccess(int status) {
        return status >= 200 && status <= 299;
    }

    /**
     * Returns the body as text, with a replacement character for each invalid byte. Read the body
     * of a successful reply with {@link #read}.
     *
     * @return the body, which is cut if it is very long
     */
    public String errorText() {
        return body.bytes().toString(StandardCharsets.UTF_8);
    }

    /**
     * Reads the body, which must be one JSON value in UTF-8.
     *
     * @param <T> the type of the value
     * @param decoder reads the value
     * @return the value
     * @throws JsonFormatException if the body is not the expected JSON
     */
    public <T> T read(JsonInput.Decoder<T> decoder) {
        if (body.cut()) {
            throw new JsonFormatException("the body is longer than " + LimitedBody.MAX + " bytes");
        }
        byte[] bytes = body.bytes().toByteArray();
        if (bytes.length == 0) throw new JsonFormatException("the body is empty");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new JsonFormatException("the body is not valid UTF-8");
        }
        return JsonInput.parse(text, decoder);
    }

    /**
     * Returns the {@code X-Request-ID} header.
     *
     * @return the request ID, or null
     */
    public @Nullable String requestId() {
        return requestId;
    }

    /**
     * Returns the {@code Retry-After} header.
     *
     * @return the header value, or null
     */
    public @Nullable String retryAfter() {
        return retryAfter;
    }

    @Override
    public String toString() {
        return "status " + status + ", " + body.bytes().size() + " bytes";
    }
}
