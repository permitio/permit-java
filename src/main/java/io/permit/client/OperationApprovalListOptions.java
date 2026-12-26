package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.RequestStatus;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Which operation approvals to list, and which page of them. A filter that is not set keeps all.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release.
 */
public final class OperationApprovalListOptions {
    private final @Nullable RequestStatus status;
    private final @Nullable String resource;
    private final @Nullable String resourceInstance;
    private final ListOptions page;

    private OperationApprovalListOptions(Builder builder) {
        this.status = builder.status;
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
                .add("resource", resource)
                .add("resource_instance", resourceInstance);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "OperationApprovalListOptions[status="
                        + status
                        + ", resource="
                        + resource
                        + ", resourceInstance="
                        + resourceInstance
                        + ", page="
                        + page
                        + "]");
    }

    /** Builds {@link OperationApprovalListOptions}. */
    public static final class Builder {
        private @Nullable RequestStatus status;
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
         * Keeps the requests for this resource instance.
         *
         * @param value the key or ID of the instance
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
        public OperationApprovalListOptions build() {
            return new OperationApprovalListOptions(this);
        }
    }
}
