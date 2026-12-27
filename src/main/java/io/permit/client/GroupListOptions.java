package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Which groups to list, and which page of them. A group is listed if it matches every filter that
 * is set.
 */
public final class GroupListOptions {
    private final @Nullable String tenant;
    private final @Nullable String resource;
    private final @Nullable String search;
    private final ListOptions page;

    private GroupListOptions(Builder builder) {
        this.tenant = builder.tenant;
        this.resource = builder.resource;
        this.search = builder.search;
        this.page = builder.page;
    }

    /**
     * Returns a builder for the first page of all groups.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the tenant filter.
     *
     * @return the key or ID of the tenant, or null for every tenant
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the resource type filter.
     *
     * @return the key or ID of the resource type, or null for every type
     */
    public @Nullable String resource() {
        return resource;
    }

    /**
     * Returns the text filter.
     *
     * @return the text, or null for every group
     */
    public @Nullable String search() {
        return search;
    }

    /**
     * Returns which page to read.
     *
     * @return the page
     */
    public ListOptions page() {
        return page;
    }

    Query query() {
        return new Query().add("tenant", tenant).add("resource", resource).add("search", search);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "GroupListOptions[tenant="
                        + tenant
                        + ", resource="
                        + resource
                        + ", search="
                        + ModelText.hidden(search)
                        + ", page="
                        + page
                        + "]");
    }

    /** Builds {@link GroupListOptions}. */
    public static final class Builder {
        private @Nullable String tenant;
        private @Nullable String resource;
        private @Nullable String search;
        private ListOptions page = ListOptions.DEFAULT;

        private Builder() {}

        /**
         * Lists only the groups of one tenant.
         *
         * @param value the key or ID of the tenant
         * @return this builder
         * @throws IllegalArgumentException if the tenant is blank
         */
        public Builder tenant(String value) {
            tenant = Arguments.notBlank("tenant", value);
            return this;
        }

        /**
         * Lists only the groups of one resource type. The API answers with status 400 if the type
         * has no role {@code member}, for example after its last group was deleted.
         *
         * @param value the key or ID of the resource type, such as {@code group}
         * @return this builder
         * @throws IllegalArgumentException if the resource type is blank
         */
        public Builder resource(String value) {
            resource = Arguments.notBlank("resource", value);
            return this;
        }

        /**
         * Lists only the groups whose key contains a text.
         *
         * @param value the text
         * @return this builder
         * @throws IllegalArgumentException if the text is blank
         */
        public Builder search(String value) {
            search = Arguments.notBlank("search", value);
            return this;
        }

        /**
         * Sets which page to read.
         *
         * @param value the page
         * @return this builder
         */
        public Builder page(ListOptions value) {
            page = Objects.requireNonNull(value, "page");
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public GroupListOptions build() {
            return new GroupListOptions(this);
        }
    }
}
