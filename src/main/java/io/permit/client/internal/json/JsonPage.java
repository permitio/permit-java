package io.permit.client.internal.json;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A list in a reply, with the counts if the API sent them.
 *
 * @param <T> the type of an item
 * @param items the items, which cannot be changed
 * @param totalCount the {@code total_count}, or null if there is none
 * @param pageCount the {@code page_count}, or null if there is none. It is the number of pages, or
 *     the number of items on older versions of the API.
 */
public record JsonPage<T>(List<T> items, @Nullable Long totalCount, @Nullable Long pageCount) {}
