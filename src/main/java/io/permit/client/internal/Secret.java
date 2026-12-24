package io.permit.client.internal;

import java.util.function.Supplier;

/** A credential that does not print. Only {@link #reveal()} returns its value. */
public final class Secret {
    /** The text that stands for a credential. */
    public static final String MARKER = "[REDACTED]";

    // A supplier keeps the value away from tools that print the fields of an object.
    private final Supplier<String> value;

    private Secret(String value) {
        this.value = () -> value;
    }

    /**
     * Wraps a credential that is sent in an HTTP header.
     *
     * @param setting the option or environment variable that gave the value, for the error
     * @param value the credential
     * @return the wrapped credential
     * @throws IllegalArgumentException if a header cannot hold the value. The message does not
     *     quote it.
     */
    public static Secret of(String setting, String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException(setting + " is empty");
        }
        if (!value.chars().allMatch(c -> c > ' ' && c < 0x7f)) {
            throw new IllegalArgumentException(
                    setting
                            + " holds a space, a line break or another character that is not"
                            + " valid");
        }
        return new Secret(value);
    }

    /**
     * Returns the credential, to send it or to search for it.
     *
     * @return the credential
     */
    public String reveal() {
        return value.get();
    }

    @Override
    public String toString() {
        return MARKER;
    }
}
