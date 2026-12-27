package io.permit.client.model;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The credential that the Permit proxy adds to the requests it sends on. It does not print.
 *
 * <p>It gives the proxy config its {@link AuthMechanism}, so there is no need to set that: {@link
 * AuthMechanism#BEARER} for {@link #bearer}, {@link AuthMechanism#BASIC} for {@link #basic} and
 * {@link AuthMechanism#HEADERS} for {@link #headers}. A text that was read from a proxy config does
 * not say if it is a token or a user name and password. To create a proxy config with it, also set
 * the auth mechanism that was read.
 *
 * <p>A proxy config is never sent with a secret that has no credential in it. For a proxy config
 * without a credential, clear the secret and the auth mechanism.
 */
public final class ProxyConfigSecret {
    /** The API gives this in place of a credential, and keeps the stored one if it gets this. */
    private static final String MASK = "********";

    // Suppliers keep the values away from tools that print the fields of an object.
    private final Supplier<@Nullable String> text;
    private final Supplier<@Nullable Map<String, String>> headers;
    // Null if a text can be of either kind. Not a part of equals, which compares the credentials.
    private final @Nullable AuthMechanism mechanism;

    private ProxyConfigSecret(
            @Nullable String text,
            @Nullable Map<String, String> headers,
            @Nullable AuthMechanism mechanism) {
        this.text = () -> text;
        this.headers = () -> headers;
        this.mechanism = MASK.equals(text) ? null : mechanism;
    }

    /**
     * Returns a bearer token.
     *
     * @param token the token
     * @return the credential
     * @throws IllegalArgumentException if the token is blank
     */
    public static ProxyConfigSecret bearer(String token) {
        return new ProxyConfigSecret(
                        Objects.requireNonNull(token, "token"), null, AuthMechanism.BEARER)
                .withCredential();
    }

    /**
     * Returns a user name and a password. One of them can be empty, because some services take a
     * key as the user name or as the password alone.
     *
     * @param username the user name, which cannot hold a colon
     * @param password the password
     * @return the credential
     * @throws IllegalArgumentException if the user name holds a colon, or both are blank
     */
    public static ProxyConfigSecret basic(String username, String password) {
        if (username.contains(":")) {
            throw new IllegalArgumentException("username holds a colon");
        }
        return new ProxyConfigSecret(
                        username + ":" + Objects.requireNonNull(password, "password"),
                        null,
                        AuthMechanism.BASIC)
                .withCredential();
    }

    /**
     * Returns headers that hold the credential.
     *
     * @param headers the values of the headers by name
     * @return the credential
     * @throws IllegalArgumentException if there are no headers, or a value is blank
     */
    public static ProxyConfigSecret headers(Map<String, String> headers) {
        return ofHeaders(headers).withCredential();
    }

    private static ProxyConfigSecret ofHeaders(Map<String, String> headers) {
        return new ProxyConfigSecret(null, JsonValues.copy(headers), AuthMechanism.HEADERS);
    }

    /** Returns this secret, or fails if there is no credential in it. */
    private ProxyConfigSecret withCredential() {
        String login = text.get();
        Map<String, String> values = headers.get();
        boolean blank =
                values == null
                        ? login == null || login.replaceFirst(":", "").isBlank()
                        : values.isEmpty() || values.values().stream().anyMatch(String::isBlank);
        if (blank) {
            throw new IllegalArgumentException(
                    "The secret of the proxy config is blank, has no headers or has a blank header."
                            + " For a proxy config without a credential, call clearSecret and"
                            + " clearAuthMechanism.");
        }
        return this;
    }

    /**
     * Returns the token, or the user name and the password with a colon between them. Do not log
     * it.
     *
     * @return the credential, or null if it is in headers
     */
    public @Nullable String revealText() {
        return text.get();
    }

    /**
     * Returns the headers. Do not log them.
     *
     * @return the headers, or null if the credential is a text
     */
    public @Nullable Map<String, String> revealHeaders() {
        return headers.get();
    }

    /**
     * Returns the auth mechanism to send with a secret: the one that is set, or else that of the
     * secret.
     *
     * @throws IllegalStateException if the secret needs another one than what is set
     */
    static @Nullable AuthMechanism mechanism(
            @Nullable ProxyConfigSecret secret, @Nullable AuthMechanism set, boolean cleared) {
        AuthMechanism needed = secret == null ? null : secret.mechanism;
        if (needed == null) return set;
        if (cleared || (set != null && set.isKnown() && !set.equals(needed))) {
            throw new IllegalStateException(
                    "The secret needs the auth mechanism "
                            + needed
                            + ". Leave out authMechanism, or give another secret.");
        }
        return set == null ? needed : set;
    }

    static ProxyConfigSecret read(JsonInput in) {
        return in.nextIsString()
                ? new ProxyConfigSecret(in.string(), null, null)
                : ofHeaders(in.read(JsonInput.map(JsonInput::string)));
    }

    static void write(JsonOutput out, ProxyConfigSecret secret) {
        // One that was read from a proxy config can have no credential.
        String text = secret.withCredential().revealText();
        Map<String, String> headers = secret.revealHeaders();
        if (text != null) {
            out.string(text);
        } else if (headers != null) {
            JsonOutput.map(JsonOutput::string).encode(out, headers);
        }
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof ProxyConfigSecret that
                && Objects.equals(revealText(), that.revealText())
                && Objects.equals(revealHeaders(), that.revealHeaders());
    }

    @Override
    public int hashCode() {
        return Objects.hash(revealText(), revealHeaders());
    }

    /** Returns a marker in place of the credential. */
    @Override
    public String toString() {
        return "[REDACTED]";
    }
}
