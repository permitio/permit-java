package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.IntFunction;

class PagedTest {
    private final List<Integer> pages = new ArrayList<>();
    private final List<Integer> sizes = new ArrayList<>();

    private Paged<String> paged(ListOptions options, IntFunction<Page<String>> source) {
        return new Paged<>(
                request -> {
                    pages.add(request.page());
                    sizes.add(request.perPage());
                    return source.apply(request.page());
                },
                Caller.MAX_PER_PAGE,
                options);
    }

    private Paged<String> paged(IntFunction<Page<String>> source) {
        return paged(ListOptions.DEFAULT, source);
    }

    private static IntFunction<Page<String>> source(Long total, List<List<String>> content) {
        return page ->
                new Page<>(page <= content.size() ? content.get(page - 1) : List.of(), page, total);
    }

    private static List<String> read(Paged<String> paged) {
        return paged.stream().toList();
    }

    @Test
    void endsOnAnEmptyPageAndReadsPastAShortOne() {
        List<List<String>> content = List.of(List.of("a", "b"), List.of("c"), List.of("d"));
        assertEquals(List.of("a", "b", "c", "d"), read(paged(source(null, content))));
        assertEquals(List.of(1, 2, 3, 4), pages);
        assertEquals(List.of(100, 100, 100, 100), sizes);
    }

    @Test
    void aPageHasItsNumber() {
        assertEquals(3, new Page<>(List.of("a"), 3, null).page());
    }

    @Test
    void emptyListIsOneRequest() {
        assertEquals(List.of(), read(paged(source(0L, List.of()))));
        assertEquals(List.of(1), pages);
    }

    @Test
    void doesNotEndAtTheTotal() {
        List<List<String>> content = List.of(List.of("a", "b"), List.of("c"));
        assertEquals(List.of("a", "b", "c"), read(paged(source(2L, content))));
        assertEquals(List.of(1, 2, 3), pages);
    }

    @Test
    void startsAtTheGivenPage() {
        List<List<String>> content = List.of(List.of("a"), List.of("b"), List.of("c"));
        assertEquals(
                List.of("b", "c"),
                read(paged(ListOptions.builder().page(2).build(), source(null, content))));
        assertEquals(List.of(2, 3, 4), pages);
    }

    @Test
    void asksForNoMoreThanTheLargestPage() {
        read(paged(ListOptions.builder().perPage(500).build(), source(null, List.of())));
        read(paged(ListOptions.builder().perPage(7).build(), source(null, List.of())));
        assertEquals(List.of(100, 7), sizes);
    }

    @Test
    void endsWhenThePageRepeatsTwice() {
        assertEquals(
                List.of("a", "b"), read(paged(page -> new Page<>(List.of("a", "b"), page, null))));
        assertEquals(List.of(1, 2, 3), pages);
    }

    @Test
    void goesOnAfterOneRepeatedPage() {
        List<List<String>> content =
                List.of(List.of("a"), List.of("a"), List.of("b"), List.of("b"), List.of("c"));
        assertEquals(List.of("a", "b", "c"), read(paged(source(null, content))));
    }

    @Test
    void readsAPageOnlyWhenNeededAndEachLoopStartsAgain() {
        Paged<String> paged = paged(source(null, List.of(List.of("a", "b"), List.of("c"))));
        assertEquals(List.of(), pages);
        assertEquals(List.of("a", "b"), paged.stream().limit(2).toList());
        assertEquals(List.of(1), pages);
        assertEquals("a", paged.iterator().next());
        assertEquals(List.of(1, 1), pages);
    }

    @Test
    void asksForTheSamePageAgainAfterAFailure() {
        IntFunction<Page<String>> source = source(null, List.of(List.of("a"), List.of("b")));
        Paged<String> paged =
                paged(page -> {
                    if (pages.size() == 2) throw new IllegalStateException("once");
                    return source.apply(page);
                });
        Iterator<String> items = paged.iterator();
        assertEquals("a", items.next());
        assertThrows(IllegalStateException.class, items::hasNext);
        assertEquals("b", items.next());
        assertFalse(items.hasNext());
        assertThrows(NoSuchElementException.class, items::next);
        assertEquals(List.of(1, 2, 2, 3), pages);
    }

    @Test
    void optionsRefuseNumbersBelowOne() {
        ListOptions.Builder builder = ListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.page(0));
        assertThrows(IllegalArgumentException.class, () -> builder.perPage(0));
        assertEquals(1, builder.build().page());
        assertNull(builder.build().perPage());
        assertTrue(builder.perPage(5).page(3).build().toString().contains("page=3, perPage=5"));
    }
}
