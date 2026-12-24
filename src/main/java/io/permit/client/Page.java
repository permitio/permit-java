package io.permit.client;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * One page of a list.
 *
 * @param <T> the type of an item
 */
public final class Page<T> {
    private final List<T> items;
    private final int page;
    private final @Nullable Long totalCount;

    Page(List<T> items, int page, @Nullable Long totalCount) {
        this.items = items;
        this.page = page;
        this.totalCount = totalCount;
    }

    /**
     * Returns the items of this page. A page after the last one has none.
     *
     * @return the items, in the order of the API. The list cannot be changed.
     */
    public List<T> items() {
        return items;
    }

    /**
     * Returns the number of this page.
     *
     * @return the number, from 1
     */
    public int page() {
        return page;
    }

    /**
     * Returns how many items all pages have together.
     *
     * @return the number of items, or null if the API does not say it for this list
     */
    public @Nullable Long totalCount() {
        return totalCount;
    }

    @Override
    public String toString() {
        return "Page[page=" + page + ", items=" + items.size() + ", totalCount=" + totalCount + "]";
    }
}
