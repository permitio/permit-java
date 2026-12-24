package io.permit.client;

import org.jspecify.annotations.Nullable;

/**
 * Which page of a list to read, and how many items it has.
 *
 * <p>A method that reads all pages starts at this page. It asks for the largest page that the API
 * gives, unless a smaller size is set here.
 */
public final class ListOptions {
    static final ListOptions DEFAULT = builder().build();

    private final int page;
    private final @Nullable Integer perPage;

    private ListOptions(int page, @Nullable Integer perPage) {
        this.page = page;
        this.perPage = perPage;
    }

    /**
     * Returns a builder for the first page, with the number of items that the API gives by default.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of the page.
     *
     * @return the number, from 1
     */
    public int page() {
        return page;
    }

    /**
     * Returns how many items to ask for.
     *
     * @return the number of items, or null for the default of the API
     */
    public @Nullable Integer perPage() {
        return perPage;
    }

    @Override
    public String toString() {
        return "ListOptions[page=" + page + ", perPage=" + perPage + "]";
    }

    /** Builds {@link ListOptions}. */
    public static final class Builder {
        private int page = 1;
        private @Nullable Integer perPage;

        private Builder() {}

        /**
         * Sets the number of the page.
         *
         * @param value the number, from 1
         * @return this builder
         * @throws IllegalArgumentException if the number is less than 1
         */
        public Builder page(int value) {
            if (value < 1) throw new IllegalArgumentException("page is less than 1");
            page = value;
            return this;
        }

        /**
         * Sets how many items a page has. The API refuses or lowers a number above its own limit,
         * which is 100 for most lists.
         *
         * @param value the number of items
         * @return this builder
         * @throws IllegalArgumentException if the number is less than 1
         */
        public Builder perPage(int value) {
            if (value < 1) throw new IllegalArgumentException("perPage is less than 1");
            perPage = value;
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public ListOptions build() {
            return new ListOptions(page, perPage);
        }
    }
}
