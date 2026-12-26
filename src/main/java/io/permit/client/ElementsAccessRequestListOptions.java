package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.RequestStatus;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Which access requests to list, and which page of them. A filter that is not set keeps all, but
 * some configurations need {@link Builder#resourceInstance}.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release.
 */
public final class ElementsAccessRequestListOptions {
    private final @Nullable RequestStatus status;
    private final @Nullable String tenant;
    private final @Nullable String role;
    private final @Nullable String resource;
    private final @Nullable String resourceInstance;
    private final ListOptions page;

    private ElementsAccessRequestListOptions(Builder builder) {
        this.status = builder.status;
        this.tenant = builder.tenant;
        this.role = builder.role;
        this.resource = builder.resource;
        this.resourceInstance = builder.resourceInstance;
        this.page = builder.page;
    }

    /**
     * Returns a builder without filters, for the first page.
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
     * Returns the status that the requests must have.
     *
     * @return the status, or null for any
     */
    public @Nullable RequestStatus status() {
        return status;
    }

    /**
     * Returns the tenant that the requests must be in.
     *
     * @return the tenant, or null for any
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the role that the requests must be for.
     *
     * @return the role, or null for any
     */
    public @Nullable String role() {
        return role;
    }

    /**
     * Returns the resource that the requests must be for.
     *
     * @return the resource, or null for any
     */
    public @Nullable String resource() {
        return resource;
    }

    /**
     * Returns the resource instance that the requests must be for.
     *
     * @return the instance, or null for any
     */
    public @Nullable String resourceInstance() {
        return resourceInstance;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("status", status == null ? null : status.value())
                .add("tenant", tenant)
                .add("role", role)
                .add("resource", resource)
                .add("resource_instance_id", resourceInstance);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ElementsAccessRequestListOptions[status="
                        + status
                        + ", tenant="
                        + tenant
                        + ", role="
                        + role
                        + ", resource="
                        + resource
                        + ", resourceInstance="
                        + resourceInstance
                        + ", page="
                        + page
                        + "]");
    }

    /** Builds {@link ElementsAccessRequestListOptions}. */
    public static final class Builder {
        private @Nullable RequestStatus status;
        private @Nullable String tenant;
        private @Nullable String role;
        private @Nullable String resource;
        private @Nullable String resourceInstance;
        private ListOptions page = ListOptions.DEFAULT;

        private Builder() {}

        /**
         * Keeps the requests with this status.
         *
         * @param value the status
         * @return this builder
         * @throws IllegalArgumentException if the status is blank
         */
        public Builder status(RequestStatus value) {
            Arguments.notBlank("status", Objects.requireNonNull(value, "status").value());
            status = value;
            return this;
        }

        /**
         * Keeps the requests in this tenant.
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
         * Keeps the requests for this role.
         *
         * @param value the key or ID of the role
         * @return this builder
         * @throws IllegalArgumentException if the role is blank
         */
        public Builder role(String value) {
            role = Arguments.notBlank("role", value);
            return this;
        }

        /**
         * Keeps the requests for this resource.
         *
         * @param value the key or ID of the resource
         * @return this builder
         * @throws IllegalArgumentException if the resource is blank
         */
        public Builder resource(String value) {
            resource = Arguments.notBlank("resource", value);
            return this;
        }

        /**
         * Keeps the requests for this resource instance. An Elements configuration for the
         * instances of a resource needs it: without it, the call throws a {@link
         * PermitApiException} with status 400. For a configuration for tenants, the API ignores it.
         *
         * @param value the key of the instance without its resource, such as {@code doc-1}, or its
         *     ID
         * @return this builder
         * @throws IllegalArgumentException if the instance is blank
         */
        public Builder resourceInstance(String value) {
            resourceInstance = Arguments.notBlank("resourceInstance", value);
            return this;
        }

        /**
         * Sets which page to read, and its size.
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
        public ElementsAccessRequestListOptions build() {
            return new ElementsAccessRequestListOptions(this);
        }
    }
}
