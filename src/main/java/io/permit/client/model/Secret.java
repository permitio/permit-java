package io.permit.client.model;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;

import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

/** A credential that does not print. Only {@link #reveal()} returns its value. */
public final class Secret {
    static {
        ModelAccess.install(new GeneratedCodecs());
    }

    // A supplier keeps the value away from tools that print the fields of an object.
    private final Supplier<String> value;

    private Secret(String value) {
        this.value = () -> value;
    }

    /**
     * Wraps a credential.
     *
     * @param value the credential
     * @return the wrapped credential
     */
    public static Secret of(String value) {
        return new Secret(Objects.requireNonNull(value, "value"));
    }

    /**
     * Returns the credential. Do not log it.
     *
     * @return the credential
     */
    public String reveal() {
        return value.get();
    }

    static Secret read(JsonInput in) {
        return of(in.string());
    }

    static void write(JsonOutput out, Secret secret) {
        out.string(secret.reveal());
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof Secret that && reveal().equals(that.reveal());
    }

    @Override
    public int hashCode() {
        return reveal().hashCode();
    }

    /** Returns a marker in place of the credential. */
    @Override
    public String toString() {
        return "[REDACTED]";
    }
}
