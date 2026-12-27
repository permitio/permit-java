package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which user invites to list, and which page of them. */
public final class UserInviteListOptions {
    private final ListOptions page;
    private final @Nullable String role;
    private final @Nullable String tenant;
    private final @Nullable String search;

    private UserInviteListOptions(Builder builder) {
        this.page = builder.page;
        this.role = builder.role;
        this.tenant = builder.tenant;
        this.search = builder.search;
    }

    /**
     * Returns a builder for the first page of all user invites.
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
     * Returns the role of the invites to list.
     *
     * @return the role, or null for all
     */
    public @Nullable String role() {
        return role;
    }

    /**
     * Returns the tenant of the invites to list.
     *
     * @return the tenant, or null for all
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the text to search for.
     *
     * @return the text, or null for all
     */
    public @Nullable String search() {
        return search;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query().add("role", role).add("tenant", tenant).add("search", search);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "UserInviteListOptions[page="
                        + page
                        + ", role="
                        + role
                        + ", tenant="
                        + tenant
                        + ", search="
                        + ModelText.hidden(search)
                        + "]");
    }

    /** Builds {@link UserInviteListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String role;
        private @Nullable String tenant;
        private @Nullable String search;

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
         * Lists only the invites to a role.
         *
         * @param value the role
         * @return this builder
         * @throws IllegalArgumentException if the role is blank
         */
        public Builder role(String value) {
            role = Arguments.notBlank("role", value);
            return this;
        }

        /**
         * Lists only the invites to a tenant.
         *
         * @param value the tenant
         * @return this builder
         * @throws IllegalArgumentException if the tenant is blank
         */
        public Builder tenant(String value) {
            tenant = Arguments.notBlank("tenant", value);
            return this;
        }

        /**
         * Lists only the invites whose email, key or name has a text.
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
         * Returns the options.
         *
         * @return the options
         */
        public UserInviteListOptions build() {
            return new UserInviteListOptions(this);
        }
    }
}
