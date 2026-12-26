package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.ApiKeyObjectType;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which API keys to list, and which page of them. */
public final class ApiKeyListOptions {
    private final ListOptions page;
    private final @Nullable ApiKeyObjectType objectType;
    private final @Nullable String projectId;

    private ApiKeyListOptions(Builder builder) {
        this.page = builder.page;
        this.objectType = builder.objectType;
        this.projectId = builder.projectId;
    }

    /**
     * Returns a builder for the first page of all API keys.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns which page to read.
     *
     * @return the page
     */
    public ListOptions page() {
        return page;
    }

    /**
     * Returns the level of the keys to list.
     *
     * @return the level, or null for all keys
     */
    public @Nullable ApiKeyObjectType objectType() {
        return objectType;
    }

    /**
     * Returns the project of the keys to list.
     *
     * @return the ID of the project, or null for all keys
     */
    public @Nullable String projectId() {
        return projectId;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("object_type", objectType == null ? null : objectType.value())
                .add("proj_id", projectId);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ApiKeyListOptions[page="
                        + page
                        + ", objectType="
                        + objectType
                        + ", projectId="
                        + projectId
                        + "]");
    }

    /** Builds {@link ApiKeyListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable ApiKeyObjectType objectType;
        private @Nullable String projectId;

        private Builder() {}

        /**
         * Sets which page to read, and how many items it has.
         *
         * @param value the page
         * @return this builder
         */
        public Builder page(ListOptions value) {
            page = Objects.requireNonNull(value, "page");
            return this;
        }

        /**
         * Lists only the keys of one level, such as {@link ApiKeyObjectType#ENV} for keys that act
         * on one environment.
         *
         * @param value the level
         * @return this builder
         * @throws IllegalArgumentException if the level is blank
         */
        public Builder objectType(ApiKeyObjectType value) {
            Arguments.notBlank("objectType", Objects.requireNonNull(value, "objectType").value());
            objectType = value;
            return this;
        }

        /**
         * Lists only the keys that act on one project or on an environment of it.
         *
         * @param value the ID of the project. The API does not find a project by its key here.
         * @return this builder
         * @throws IllegalArgumentException if the ID is blank
         */
        public Builder projectId(String value) {
            projectId = Arguments.notBlank("projectId", value);
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public ApiKeyListOptions build() {
            return new ApiKeyListOptions(this);
        }
    }
}
