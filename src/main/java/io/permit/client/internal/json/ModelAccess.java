package io.permit.client.internal.json;

import io.permit.client.model.Secret;

import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Gives the client the codecs of the models. The models keep them out of their public API, so the
 * model package hands them over when {@link Secret}, one of its classes, is initialized.
 */
public final class ModelAccess {
    private static volatile @Nullable ModelCodecs installed;

    private ModelAccess() {}

    /**
     * Returns the codecs.
     *
     * @return the codecs of the models that a request or a reply holds
     */
    public static ModelCodecs codecs() {
        ModelCodecs codecs = installed;
        if (codecs != null) return codecs;
        try {
            MethodHandles.lookup().ensureInitialized(Secret.class);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Secret is a public class.", e);
        }
        return Objects.requireNonNull(installed, "Secret installs the codecs");
    }

    /**
     * Keeps the codecs. Only the model package calls it.
     *
     * @param codecs the codecs
     */
    public static void install(ModelCodecs codecs) {
        installed = codecs;
    }
}
