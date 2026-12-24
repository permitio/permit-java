package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Which role assignments to list, and which page of them. An assignment has to match every filter
 * that is set. A page can have up to 1000 items.
 */
public final class RoleAssignmentListOptions {
    private final ListOptions page;
    private final List<String> users;
    private final List<String> roles;
    private final List<String> tenants;
    private final @Nullable String resource;
    private final @Nullable String resourceInstance;
    private final boolean includeTotalCount;

    private RoleAssignmentListOptions(Builder builder) {
        this.page = builder.page;
        this.users = builder.users;
        this.roles = builder.roles;
        this.tenants = builder.tenants;
        this.resource = builder.resource;
        this.resourceInstance = builder.resourceInstance;
        this.includeTotalCount = builder.includeTotalCount;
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
     * Returns the users whose assignments to list.
     *
     * @return the users, or an empty list for all
     */
    public List<String> users() {
        return users;
    }

    /**
     * Returns the roles whose assignments to list.
     *
     * @return the roles, or an empty list for all
     */
    public List<String> roles() {
        return roles;
    }

    /**
     * Returns the tenants whose assignments to list.
     *
     * @return the tenants, or an empty list for all
     */
    public List<String> tenants() {
        return tenants;
    }

    /**
     * Returns the resource on whose instances the roles are.
     *
     * @return the resource, or null for all
     */
    public @Nullable String resource() {
        return resource;
    }

    /**
     * Returns the resource instance that the roles are on.
     *
     * @return the instance, or null for all
     */
    public @Nullable String resourceInstance() {
        return resourceInstance;
    }

    /**
     * Returns whether to ask for {@link Page#totalCount()}.
     *
     * @return whether to ask for it
     */
    public boolean includeTotalCount() {
        return includeTotalCount;
    }

    /** Returns the filters as query parameters. The page and the total count are not among them. */
    Query filters() {
        return new Query()
                .addAll("user", users)
                .addAll("role", roles)
                .addAll("tenant", tenants)
                .add("resource", resource)
                .add("resource_instance", resourceInstance);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "RoleAssignmentListOptions[page="
                        + page
                        + ", users="
                        + users
                        + ", roles="
                        + roles
                        + ", tenants="
                        + tenants
                        + ", resource="
                        + resource
                        + ", resourceInstance="
                        + resourceInstance
                        + ", includeTotalCount="
                        + includeTotalCount
                        + "]");
    }

    /** Builds {@link RoleAssignmentListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private List<String> users = List.of();
        private List<String> roles = List.of();
        private List<String> tenants = List.of();
        private @Nullable String resource;
        private @Nullable String resourceInstance;
        private boolean includeTotalCount;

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
         * Lists only the assignments of some users.
         *
         * @param values the keys or IDs of up to 100 users. An empty list does not filter, so it
         *     lists the assignments of all users.
         * @return this builder
         * @throws IllegalArgumentException if a user is blank
         */
        public Builder users(List<String> values) {
            users = texts("users", values);
            return this;
        }

        /**
         * Lists only the assignments of some roles.
         *
         * @param values the keys or IDs of up to 100 roles. An empty list does not filter, so it
         *     lists the assignments of all roles.
         * @return this builder
         * @throws IllegalArgumentException if a role is blank
         */
        public Builder roles(List<String> values) {
            roles = texts("roles", values);
            return this;
        }

        /**
         * Lists only the assignments in some tenants.
         *
         * @param values the keys or IDs of up to 100 tenants. An empty list does not filter, so it
         *     lists the assignments in all tenants.
         * @return this builder
         * @throws IllegalArgumentException if a tenant is blank
         */
        public Builder tenants(List<String> values) {
            tenants = texts("tenants", values);
            return this;
        }

        /**
         * Lists only the assignments on the instances of a resource.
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
         * Lists only the assignments on a resource instance. Set at most one tenant with it,
         * because the API looks for the instance only in the last one.
         *
         * @param value the instance, such as {@code document:doc-1}, or its ID. The call throws
         *     {@link NotFoundException} if there is no such instance.
         * @return this builder
         * @throws IllegalArgumentException if the instance is blank
         */
        public Builder resourceInstance(String value) {
            resourceInstance = Arguments.notBlank("resourceInstance", value);
            return this;
        }

        /**
         * Sets whether to ask for {@link Page#totalCount()}, which is null without this. The
         * default is false. {@link RoleAssignmentsService#listDetailed} always gives it.
         *
         * <p>The API marks its parameter for this as deprecated.
         *
         * @param value whether to ask for it
         * @return this builder
         */
        public Builder includeTotalCount(boolean value) {
            includeTotalCount = value;
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public RoleAssignmentListOptions build() {
            return new RoleAssignmentListOptions(this);
        }

        private static List<String> texts(String name, List<String> values) {
            List<String> copy = List.copyOf(values);
            copy.forEach(value -> Arguments.notBlank(name, value));
            return copy;
        }
    }
}
