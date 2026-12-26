package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which users of a tenant to list, and which page of them. */
public final class TenantUserListOptions {
    private final ListOptions page;
    private final @Nullable String search;
    private final @Nullable String role;
    private final boolean includeResourceInstanceRoles;

    private TenantUserListOptions(Builder builder) {
        this.page = builder.page;
        this.search = builder.search;
        this.role = builder.role;
        this.includeResourceInstanceRoles = builder.includeResourceInstanceRoles;
    }

    /**
     * Returns a builder for the first page of all users of a tenant.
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
     * Returns the text to search for in the email, key, first name and last name.
     *
     * @return the text, or null for all
     */
    public @Nullable String search() {
        return search;
    }

    /**
     * Returns the role that the users must have.
     *
     * @return the role, or null for all
     */
    public @Nullable String role() {
        return role;
    }

    /**
     * Returns whether to read the roles that the users have on resource instances.
     *
     * @return true to read them
     */
    public boolean includeResourceInstanceRoles() {
        return includeResourceInstanceRoles;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("search", search)
                .add("role", role)
                .add(
                        "include_resource_instance_roles",
                        includeResourceInstanceRoles ? "true" : null);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "TenantUserListOptions[page="
                        + page
                        + ", search="
                        + ModelText.hidden(search)
                        + ", role="
                        + role
                        + ", includeResourceInstanceRoles="
                        + includeResourceInstanceRoles
                        + "]");
    }

    /** Builds {@link TenantUserListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String search;
        private @Nullable String role;
        private boolean includeResourceInstanceRoles;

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
         * Lists only the users whose email, key, first name or last name has a text.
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
         * Lists only the users who have a role in the tenant. Roles on resource instances do not
         * count.
         *
         * @param value the key or ID of the role. An empty string lists the users of the tenant who
         *     have no role at all, also none in another tenant or on a resource instance.
         * @return this builder
         */
        public Builder role(String value) {
            role = Objects.requireNonNull(value, "role");
            return this;
        }

        /**
         * Sets whether to read the roles that the users have on resource instances.
         *
         * @param value true to read them
         * @return this builder
         */
        public Builder includeResourceInstanceRoles(boolean value) {
            includeResourceInstanceRoles = value;
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public TenantUserListOptions build() {
            return new TenantUserListOptions(this);
        }
    }
}
