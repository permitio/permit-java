package io.permit.client;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * All items of a list. A loop reads each page when it needs it, so a loop that stops early does not
 * read the rest.
 *
 * <p>Each loop and each stream starts again at the first page. Each page is a call with its own
 * timeout and retries, and throws the exceptions of a call. After one, {@code hasNext()} asks for
 * the same page again. If the list changes during a loop, the loop can miss an item or give it
 * twice.
 *
 * @param <T> the type of an item
 */
public final class Paged<T> implements Iterable<T> {
    private final Function<ListOptions, Page<T>> loader;
    private final int firstPage;
    private final int perPage;

    Paged(Function<ListOptions, Page<T>> loader, int maxPerPage, ListOptions options) {
        this.loader = loader;
        this.firstPage = options.page();
        Integer size = options.perPage();
        this.perPage = size == null ? maxPerPage : Math.min(size, maxPerPage);
    }

    /**
     * Returns an iterator that starts at the first page. It is not safe for concurrent use.
     *
     * @return the iterator
     */
    @Override
    public Iterator<T> iterator() {
        return new Items();
    }

    /**
     * Returns the items as a stream, which reads pages as it needs them.
     *
     * @return a sequential stream
     */
    public Stream<T> stream() {
        return StreamSupport.stream(spliterator(), false);
    }

    private final class Items implements Iterator<T> {
        private int nextPage = firstPage;
        private boolean finished;
        private boolean repeated;
        private List<T> current = List.of();
        private Iterator<T> items = current.iterator();

        @Override
        public boolean hasNext() {
            while (!items.hasNext() && !finished) load();
            return items.hasNext();
        }

        @Override
        public T next() {
            if (!hasNext()) throw new NoSuchElementException();
            return items.next();
        }

        /**
         * Reads the next page. Only an empty or a repeated page ends the list. The counts of the
         * reply do not, because their meaning differs between API versions, and neither does a page
         * with fewer items than asked for, because the API can give those before the end.
         */
        private void load() {
            Page<T> page =
                    loader.apply(ListOptions.builder().page(nextPage).perPage(perPage).build());
            nextPage++;
            if (page.items().isEmpty()) {
                finished = true;
                return;
            }
            // A route that ignores the page number gives the same page forever. One repeated page
            // can also mean that new items moved a page back, so only the second one ends the list.
            if (page.items().equals(current)) {
                finished = repeated;
                repeated = true;
                return;
            }
            repeated = false;
            current = page.items();
            items = current.iterator();
        }
    }
}
