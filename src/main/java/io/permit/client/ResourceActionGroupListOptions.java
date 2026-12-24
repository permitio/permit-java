package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.JsonValues;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Which action groups of a resource to list, and which page of them. */
public final class ResourceActionGroupListOptions {
    private final ListOptions page;
    private final Map<String, String> attributes;

    private ResourceActionGroupListOptions(Builder builder) {
        this.page = builder.page;
        this.attributes = JsonValues.copy(builder.attributes);
    }

    /**
     * Returns a builder for the first page of all action groups.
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
     * Returns the attribute values to filter by.
     *
     * @return the name of each attribute, with the text that the API compares its value with
     */
    public Map<String, String> attributes() {
        return attributes;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return AttributeFilters.addTo(new Query(), attributes);
    }

    @Override
    public String toString() {
        return "ResourceActionGroupListOptions[page="
                + page
                + ", attributes="
                + AttributeFilters.print(attributes)
                + "]";
    }

    /** Builds {@link ResourceActionGroupListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private final Map<String, String> attributes = new LinkedHashMap<>();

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
         * Lists only action groups that have a value for an attribute, such as {@code
         * attributeEquals("risk", "high")}. Call this once for each attribute; the list has the
         * action groups that match all of them.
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
        public ResourceActionGroupListOptions build() {
            return new ResourceActionGroupListOptions(this);
        }
    }
}
