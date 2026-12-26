package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.SearchOperator;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which users to list, and which page of them. */
public final class UserListOptions {
    private final ListOptions page;
    private final @Nullable String search;
    private final @Nullable SearchOperator searchOperator;
    private final @Nullable String role;
    private final boolean includeResourceInstanceRoles;

    private UserListOptions(Builder builder) {
        this.page = builder.page;
        this.search = builder.search;
        this.searchOperator = builder.searchOperator;
        this.role = builder.role;
        this.includeResourceInstanceRoles = builder.includeResourceInstanceRoles;
    }

    /**
     * Returns a builder for the first page of all users.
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
     * Returns the text to search for.
     *
     * @return the text, or null for all users
     */
    public @Nullable String search() {
        return search;
    }

    /**
     * Returns where the text of the search has to be.
     *
     * @return the operator, or null for the default of the API
     */
    public @Nullable SearchOperator searchOperator() {
        return searchOperator;
    }

    /**
     * Returns the role that the users have.
     *
     * @return the role, an empty string for users without a role, or null for all users
     */
    public @Nullable String role() {
        return role;
    }

    /**
     * Returns whether to ask for the roles on resource instances.
     *
     * @return whether to ask for them
     */
    public boolean includeResourceInstanceRoles() {
        return includeResourceInstanceRoles;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("search", search)
                .add("search_operator", searchOperator == null ? null : searchOperator.value())
                .add("role", role)
                .add(
                        "include_resource_instance_roles",
                        includeResourceInstanceRoles ? "true" : null);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "UserListOptions[page="
                        + page
                        + ", search="
                        + ModelText.hidden(search)
                        + ", searchOperator="
                        + searchOperator
                        + ", role="
                        + role
                        + ", includeResourceInstanceRoles="
                        + includeResourceInstanceRoles
                        + "]");
    }

    /** Builds {@link UserListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String search;
        private @Nullable SearchOperator searchOperator;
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
         * Lists only users whose key, email, first name or last name has a text, in upper or lower
         * case.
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
         * Sets where the text of {@link #search} has to be. The default is {@link
         * SearchOperator#CONTAINS}.
         *
         * @param value the operator
         * @return this builder
         * @throws IllegalArgumentException if the operator is blank
         */
        public Builder searchOperator(SearchOperator value) {
            Arguments.notBlank(
                    "searchOperator", Objects.requireNonNull(value, "searchOperator").value());
            searchOperator = value;
            return this;
        }

        /**
         * Lists only users who have a role in a tenant. Roles on resource instances do not count.
         *
         * @param value the key or ID of the role. An empty string lists the users who have no role
         *     at all, also none on a resource instance.
         * @return this builder
         */
        public Builder role(String value) {
            role = Objects.requireNonNull(value, "role");
            return this;
        }

        /**
         * Sets whether the tenants of each user also hold the roles of the user on resource
         * instances. The default is false.
         *
         * @param value whether to ask for them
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
        public UserListOptions build() {
            return new UserListOptions(this);
        }
    }
}
