package io.permit.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

class ApiSnapshotTest {
    private static final String FIXTURE = "io.permit.tools.ApiSnapshotTest$";

    static class HiddenBase {
        public void inherited() {}
    }

    public static class Open<T extends @Nullable Object> extends HiddenBase
            implements Comparable<Open<T>> {
        public static final int LIMIT = 3;
        public static final String NAME = "a\nb";
        protected final T value;
        int hiddenField;

        protected Open(T value) {
            this.value = value;
        }

        Open(T value, int hidden) {
            this(value);
        }

        @Deprecated(since = "3.1")
        public @Nullable String find(@Nullable String key, Map<String, @Nullable Object> values)
                throws IOException {
            return key;
        }

        public synchronized void all(String... keys) {}

        void hidden() {}

        @Override
        public int compareTo(Open<T> other) {
            return 0;
        }

        public enum Kind {
            FIRST
        }

        static class HiddenNested {}
    }

    public static final class Closed {
        private Closed() {}

        protected void unreachable() {}
    }

    public sealed interface Shape permits Dot {
        default void draw() {}
    }

    public record Dot(@Nullable String label) implements Shape {}

    @Test
    void recordsMembersThatCallersOrSubclassesCanUse() {
        String expected =
                """
                public static class Open<T extends @Nullable java.lang.Object> \
                extends HiddenBase implements java.lang.Comparable<Open<T>>
                    @java.lang.Deprecated(forRemoval=false, since="3.1") public \
                @Nullable java.lang.String find(@Nullable java.lang.String key, \
                java.util.Map<java.lang.String, @Nullable java.lang.Object> values) \
                throws java.io.IOException
                    protected <init>(T value)
                    protected final T value
                    public int compareTo(Open<T> other)
                    public static final int LIMIT = 3
                    public static final java.lang.String NAME = "a\\nb"
                    public void all(java.lang.String... keys)
                    public void inherited()\
                """;
        List<String> lines = ApiSnapshot.describe(Open.class).subList(0, 9);
        assertEquals(expected, String.join("\n", lines).replace(FIXTURE, ""));
    }

    @Test
    void includesNestedTypesThatCallersCanReach() {
        List<String> lines = ApiSnapshot.describe(Open.class);
        assertTrue(
                lines.contains("    public static final " + FIXTURE + "Open$Kind FIRST"),
                lines::toString);
        assertFalse(lines.toString().contains("HiddenNested"), lines::toString);
    }

    @Test
    void leavesOutProtectedMembersOfFinalClasses() {
        assertEquals(
                List.of("public static final class " + FIXTURE + "Closed"),
                ApiSnapshot.describe(Closed.class));
    }

    @Test
    void recordsSealedTypesAndRecords() {
        assertEquals(
                List.of(
                        "public abstract static sealed interface "
                                + FIXTURE
                                + "Shape permits "
                                + FIXTURE
                                + "Dot",
                        "    public default void draw()"),
                ApiSnapshot.describe(Shape.class));
        String dot = ApiSnapshot.describe(Dot.class).get(0);
        assertTrue(dot.startsWith("public static final record " + FIXTURE + "Dot("), dot);
    }

    @Test
    void reportsAddedAndRemovedLines() {
        assertEquals(List.of(), ApiSnapshot.differences(List.of("a", "b"), List.of("a", "b")));
        assertEquals(
                List.of("- b", "+ c"),
                ApiSnapshot.differences(List.of("a", "b"), List.of("a", "c")));
        assertEquals(List.of("- a"), ApiSnapshot.differences(List.of("a", "a"), List.of("a")));
    }
}
