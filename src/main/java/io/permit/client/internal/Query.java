package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.StringJoiner;

/** The query parameters of one request, in the order they were added. */
public final class Query {
    private final StringJoiner parameters = new StringJoiner("&");

    /** Creates an empty query. */
    public Query() {}

    /**
     * Creates a query with the parameters of another one, which does not change with it.
     *
     * @param other the query to copy
     */
    public Query(Query other) {
        if (other.parameters.length() > 0) parameters.add(other.parameters.toString());
    }

    /**
     * Adds a parameter, unless its value is null.
     *
     * @param name the parameter name
     * @param value the value; an empty one is sent as empty
     * @return this query
     * @throws IllegalArgumentException if the value is not valid Unicode
     */
    public Query add(String name, @Nullable String value) {
        if (value == null) return this;
        String encoded = PercentEncoder.encode(value);
        if (encoded == null) {
            throw new IllegalArgumentException(
                    "The query parameter " + name + " is not valid Unicode text");
        }
        parameters.add(PercentEncoder.encode(name) + "=" + encoded);
        return this;
    }

    /**
     * Adds a parameter once for each value, which is how the API reads a list.
     *
     * @param name the parameter name
     * @param values the values
     * @return this query
     * @throws IllegalArgumentException if a value is not valid Unicode
     */
    public Query addAll(String name, Collection<String> values) {
        values.forEach(value -> add(name, value));
        return this;
    }

    /** Returns the encoded query without a question mark, or an empty string. */
    String encoded() {
        return parameters.toString();
    }
}
