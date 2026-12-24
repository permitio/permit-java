package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which role assignments of the PDP container to list, and which page of them. */
public final class LocalRoleAssignmentListOptions {
    private final ListOptions page;
    private final @Nullable String user;
    private final @Nullable String role;
    private final @Nullable String tenant;
    private final @Nullable String resource;
    private final @Nullable String resourceInstance;

    private LocalRoleAssignmentListOptions(Builder builder) {
        this.page = builder.page;
        this.user = builder.user;
        this.role = builder.role;
        this.tenant = builder.tenant;
        this.resource = builder.resource;
        this.resourceInstance = builder.resourceInstance;
    }

    /**
     * Returns a builder for the first page of all role assignments.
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
     * Returns the user whose role assignments to list.
     *
     * @return the key of the user, or null for all
     */
    public @Nullable String user() {
        return user;
    }

    /**
     * Returns the role whose assignments to list.
     *
     * @return the key of the role, or null for all
     */
    public @Nullable String role() {
        return role;
    }

    /**
     * Returns the tenant whose role assignments to list.
     *
     * @return the key of the tenant, or null for all
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the resource type whose role assignments to list.
     *
     * @return the key of the type, or null for all
     */
    public @Nullable String resource() {
        return resource;
    }

    /**
     * Returns the object whose role assignments to list.
     *
     * @return the object, such as {@code document:budget}, or null for all
     */
    public @Nullable String resourceInstance() {
        return resourceInstance;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("user", user)
                .add("role", role)
                .add("tenant", tenant)
                .add("resource", resource)
                .add("resource_instance", resourceInstance);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "LocalRoleAssignmentListOptions[page="
                        + page
                        + ", user="
                        + user
                        + ", role="
                        + role
                        + ", tenant="
                        + tenant
                        + ", resource="
                        + resource
                        + ", resourceInstance="
                        + resourceInstance
                        + "]");
    }

    /** Builds {@link LocalRoleAssignmentListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String user;
        private @Nullable String role;
        private @Nullable String tenant;
        private @Nullable String resource;
        private @Nullable String resourceInstance;

        private Builder() {}

        /**
         * Sets which page to read, and how many items it has. The container gives 30 items if the
         * size is not set, and at most 100.
         *
         * @param value the page
         * @return this builder
         */
        public Builder page(ListOptions value) {
            page = Objects.requireNonNull(value, "page");
            return this;
        }

        /**
         * Lists only the role assignments of a user.
         *
         * @param value the key of the user
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder user(String value) {
            user = Arguments.notBlank("user", value);
            return this;
        }

        /**
         * Lists only the assignments of a role.
         *
         * @param value the key of the role
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder role(String value) {
            role = Arguments.notBlank("role", value);
            return this;
        }

        /**
         * Lists only the role assignments in a tenant.
         *
         * @param value the key of the tenant
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder tenant(String value) {
            tenant = Arguments.notBlank("tenant", value);
            return this;
        }

        /**
         * Lists only the role assignments on objects of a resource type.
         *
         * @param value the key of the type, such as {@code document}
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder resource(String value) {
            resource = Arguments.notBlank("resource", value);
            return this;
        }

        /**
         * Lists only the role assignments on an object.
         *
         * @param value the object, such as {@code document:budget}
         * @return this builder
         * @throws IllegalArgumentException if the object is blank
         */
        public Builder resourceInstance(String value) {
            resourceInstance = Arguments.notBlank("resourceInstance", value);
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public LocalRoleAssignmentListOptions build() {
            return new LocalRoleAssignmentListOptions(this);
        }
    }
}
