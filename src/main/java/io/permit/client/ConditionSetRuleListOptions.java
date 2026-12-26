package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which rules to list, and which page of them. */
public final class ConditionSetRuleListOptions {
    private final ListOptions page;
    private final @Nullable String userSet;
    private final @Nullable String permission;
    private final @Nullable String resourceSet;

    private ConditionSetRuleListOptions(Builder builder) {
        this.page = builder.page;
        this.userSet = builder.userSet;
        this.permission = builder.permission;
        this.resourceSet = builder.resourceSet;
    }

    /**
     * Returns a builder for the first page of all rules.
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
     * Returns the user set whose rules to list.
     *
     * @return the user set, or null for all
     */
    public @Nullable String userSet() {
        return userSet;
    }

    /**
     * Returns the action whose rules to list.
     *
     * @return the key of the action, or null for all
     */
    public @Nullable String permission() {
        return permission;
    }

    /**
     * Returns the resource set whose rules to list.
     *
     * @return the resource set, or null for all
     */
    public @Nullable String resourceSet() {
        return resourceSet;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("user_set", userSet)
                .add("permission", permission)
                .add("resource_set", resourceSet);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ConditionSetRuleListOptions[page="
                        + page
                        + ", userSet="
                        + userSet
                        + ", permission="
                        + permission
                        + ", resourceSet="
                        + resourceSet
                        + "]");
    }

    /** Builds {@link ConditionSetRuleListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String userSet;
        private @Nullable String permission;
        private @Nullable String resourceSet;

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
         * Lists only the rules of a user set.
         *
         * @param value the key of the user set
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder userSet(String value) {
            userSet = Arguments.notBlank("userSet", value);
            return this;
        }

        /**
         * Lists only the rules that give the permission to perform an action. The API finds no rule
         * for an action that is given with its resource, such as {@code document:read}.
         *
         * @param value only the key of the action, such as {@code read}
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder permission(String value) {
            permission = Arguments.notBlank("permission", value);
            return this;
        }

        /**
         * Lists only the rules for a resource set.
         *
         * @param value the key of the resource set
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder resourceSet(String value) {
            resourceSet = Arguments.notBlank("resourceSet", value);
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public ConditionSetRuleListOptions build() {
            return new ConditionSetRuleListOptions(this);
        }
    }
}
