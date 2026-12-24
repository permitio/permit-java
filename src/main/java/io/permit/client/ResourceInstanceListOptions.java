package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** Which resource instances to list, and which page of them. */
public final class ResourceInstanceListOptions {
    private final ListOptions page;
    private final @Nullable String tenant;
    private final @Nullable String resource;
    private final List<String> search;

    private ResourceInstanceListOptions(Builder builder) {
        this.page = builder.page;
        this.tenant = builder.tenant;
        this.resource = builder.resource;
        this.search = builder.search;
    }

    /**
     * Returns a builder for the first page of all resource instances.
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
     * Returns the tenant whose instances to list.
     *
     * @return the tenant, or null for all
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the resource whose instances to list.
     *
     * @return the resource, or null for all
     */
    public @Nullable String resource() {
        return resource;
    }

    /**
     * Returns the keys to search for.
     *
     * @return the keys, or an empty list for all
     */
    public List<String> search() {
        return search;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query().add("tenant", tenant).add("resource", resource).addAll("search", search);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ResourceInstanceListOptions[page="
                        + page
                        + ", tenant="
                        + tenant
                        + ", resource="
                        + resource
                        + ", search="
                        + search
                        + "]");
    }

    /** Builds {@link ResourceInstanceListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String tenant;
        private @Nullable String resource;
        private List<String> search = List.of();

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
         * Lists only the instances in a tenant.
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
         * Lists only the instances of a resource.
         *
         * @param value the key or ID of the resource, such as {@code document}
         * @return this builder
         * @throws IllegalArgumentException if the resource is blank
         */
        public Builder resource(String value) {
            resource = Arguments.notBlank("resource", value);
            return this;
        }

        /**
         * Lists only the instances that match one of the values. A key is given without its
         * resource, such as {@code doc-1}.
         *
         * <p>{@link ResourceInstancesService#list} and {@link ResourceInstancesService#all} find
         * each key that contains a value, in upper or lower case, and take up to 25 values. {@link
         * ResourceInstancesService#listDetailed} and {@link ResourceInstancesService#allDetailed}
         * find only equal keys, and take up to 100.
         *
         * @param values the keys or IDs. An empty list does not filter, so it lists all instances.
         * @return this builder
         * @throws IllegalArgumentException if a value is blank
         */
        public Builder search(List<String> values) {
            List<String> copy = List.copyOf(values);
            copy.forEach(value -> Arguments.notBlank("search", value));
            search = copy;
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public ResourceInstanceListOptions build() {
            return new ResourceInstanceListOptions(this);
        }
    }
}
