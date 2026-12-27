package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.ConditionSetType;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which condition sets to list, and which page of them. */
public final class ConditionSetListOptions {
    private final ListOptions page;
    private final @Nullable String search;
    private final @Nullable ConditionSetType type;
    private final boolean includeTotalCount;

    private ConditionSetListOptions(Builder builder) {
        this.page = builder.page;
        this.search = builder.search;
        this.type = builder.type;
        this.includeTotalCount = builder.includeTotalCount;
    }

    /**
     * Returns a builder for the first page of all condition sets.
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
     * @return the text, or null for all condition sets
     */
    public @Nullable String search() {
        return search;
    }

    /**
     * Returns the type to list.
     *
     * @return the type, or null for user sets and resource sets
     */
    public @Nullable ConditionSetType type() {
        return type;
    }

    /**
     * Returns whether to ask for {@link Page#totalCount()}.
     *
     * @return whether to ask for it
     */
    public boolean includeTotalCount() {
        return includeTotalCount;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("search", search)
                .add("type", type == null ? null : type.value())
                .add("include_total_count", includeTotalCount ? "true" : null);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ConditionSetListOptions[page="
                        + page
                        + ", search="
                        + search
                        + ", type="
                        + type
                        + ", includeTotalCount="
                        + includeTotalCount
                        + "]");
    }

    /** Builds {@link ConditionSetListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String search;
        private @Nullable ConditionSetType type;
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
         * Lists only condition sets whose name or key has a text.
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
         * Lists only user sets, or only resource sets.
         *
         * @param value the type
         * @return this builder
         * @throws IllegalArgumentException if the type is blank
         */
        public Builder type(ConditionSetType value) {
            Arguments.notBlank("type", Objects.requireNonNull(value, "type").value());
            type = value;
            return this;
        }

        /**
         * Sets whether to ask for {@link Page#totalCount()}, which is null without this. The
         * default is false.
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
        public ConditionSetListOptions build() {
            return new ConditionSetListOptions(this);
        }
    }
}
