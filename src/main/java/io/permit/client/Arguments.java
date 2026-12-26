package io.permit.client;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Checks the keys and texts that go into the query or the body of a request. */
final class Arguments {
    private Arguments() {}

    /** Returns a text unchanged. Refuses one that is blank, or that UTF-8 would change. */
    static String notBlank(String name, String value) {
        if (Objects.requireNonNull(value, name).isBlank()) {
            throw new IllegalArgumentException(name + " is blank");
        }
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException(name + " is not valid Unicode text");
        }
        return value;
    }

    /** Returns the key of a resource type unchanged. Refuses an object such as document:budget. */
    static String resourceType(String value) {
        if (notBlank("resource type", value).indexOf(':') >= 0) {
            throw new IllegalArgumentException(
                    "resource type holds a colon. Give the key of an object apart from its type");
        }
        return value;
    }

    /** Copies a list of texts. Refuses one with a text that {@link #notBlank} refuses. */
    static List<String> texts(String name, Collection<String> values) {
        List<String> copy = List.copyOf(values);
        copy.forEach(value -> notBlank(name, value));
        return copy;
    }

    /** Copies a list of keys. An empty one would mean every key to the PDP. */
    static List<String> keys(String name, List<String> values) {
        if (values.isEmpty()) throw new IllegalArgumentException(name + " is empty");
        return texts(name, values);
    }
}
