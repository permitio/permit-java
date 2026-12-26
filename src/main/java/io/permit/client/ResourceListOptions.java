package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Which resources to list, and which page of them. */
public final class ResourceListOptions {
    private final ListOptions page;
    private final @Nullable String search;
    private final Map<String, String> attributes;
    private final boolean includeBuiltIn;
    private final boolean includeTotalCount;

    private ResourceListOptions(Builder builder) {
        this.page = builder.page;
        this.search = builder.search;
        this.attributes = JsonValues.copy(builder.attributes);
        this.includeBuiltIn = builder.includeBuiltIn;
        this.includeTotalCount = builder.includeTotalCount;
    }

    /**
     * Returns a builder for the first page of all resources, without the built-in ones.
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
     * @return the text, or null for all resources
     */
    public @Nullable String search() {
        return search;
    }

    /**
     * Returns whether to list the resources that Permit defines itself too.
     *
     * @return whether to list them
     */
    public boolean includeBuiltIn() {
        return includeBuiltIn;
    }

    /**
     * Returns whether to ask for {@link Page#totalCount()}.
     *
     * @return whether to ask for it
     */
    public boolean includeTotalCount() {
        return includeTotalCount;
    }

    /**
     * Returns the attribute values to filter by.
     *
     * @return the name of each attribute, with the text that the API compares its value with
     */
    public Map<String, String> attributes() {
        return attributes;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return AttributeFilters.addTo(new Query().add("search", search), attributes)
                .add("include_built_in", includeBuiltIn ? "true" : null)
                .add("include_total_count", includeTotalCount ? "true" : null);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "ResourceListOptions[page="
                        + page
                        + ", search="
                        + search
                        + ", attributes="
                        + AttributeFilters.print(attributes)
                        + ", includeBuiltIn="
                        + includeBuiltIn
                        + ", includeTotalCount="
                        + includeTotalCount
                        + "]");
    }

    /** Builds {@link ResourceListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String search;
        private final Map<String, String> attributes = new LinkedHashMap<>();
        private boolean includeBuiltIn;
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
         * Lists only resources whose name or key has a text.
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
         * Sets whether to list the resources that Permit defines itself too. The default is false.
         *
         * @param value whether to list them
         * @return this builder
         */
        public Builder includeBuiltIn(boolean value) {
            includeBuiltIn = value;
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
         * Lists only resources that have a value for an attribute, such as {@code
         * attributeEquals("owner", "billing")}. The attribute is one of the {@code typeAttributes}
         * of the resource. Call this once for each attribute; the list has the resources that match
         * all of them.
         *
         * <p>The API compares the text of the values, with the same case. So {@code true} also
         * finds the text {@code "true"}, and {@code 10} does not find a value that was saved as
         * {@code 10.0}.
         *
         * @param name the name of the attribute
         * @param value a text, a number or a boolean
         * @return this builder
         * @throws IllegalArgumentException if the name is blank or has a value already, or if the
         *     value is of another type, not finite or too large
         */
        public Builder attributeEquals(String name, Object value) {
            AttributeFilters.add(attributes, name, value);
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public ResourceListOptions build() {
            return new ResourceListOptions(this);
        }
    }
}
