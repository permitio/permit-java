package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One operation to send, with everything that differs from call to call.
 *
 * @param route the operation
 * @param inScope whether the project and the environment of the client fill the first placeholders
 * @param keys a key for each other placeholder of the route
 * @param query the query parameters
 * @param headers headers for this call only
 * @param body the JSON to send, or null
 * @param syncWait how long the call asks the server to wait, for a change to reach the PDP or for a
 *     task to end, in addition to the timeout of the client
 * @param secrets the credentials that the call sends, apart from the API key of the client. No
 *     exception shows them.
 */
public record Call(
        Route route,
        boolean inScope,
        List<@Nullable String> keys,
        Query query,
        Map<String, String> headers,
        @Nullable String body,
        Duration syncWait,
        Set<String> secrets) {
    private static final Duration LONGEST = Duration.ofDays(365);
    private static final Pattern WITH_SCHEME =
            Pattern.compile("(?is)\\s*(?:bearer|basic|token)\\s+(\\S.*?)\\s*");

    /**
     * Creates a call without a query, headers or a body, for a route whose keys the caller gives.
     *
     * @param route the operation
     * @param keys a key for each placeholder of the route
     * @return the call
     */
    public static Call of(Route route, @Nullable String... keys) {
        return create(route, false, keys);
    }

    /**
     * Creates a call without a query, headers or a body, for a route that starts with the project,
     * or the project and the environment, of the client.
     *
     * @param route the operation
     * @param keys a key for each placeholder after {@code {proj_id}} and {@code {env_id}}
     * @return the call
     */
    public static Call inScope(Route route, @Nullable String... keys) {
        return create(route, true, keys);
    }

    private static Call create(Route route, boolean inScope, @Nullable String... keys) {
        // List.of would refuse a null key without naming it. The route does that with a clear
        // error.
        List<@Nullable String> copy = new ArrayList<>();
        for (String key : keys) copy.add(key);
        return new Call(
                route,
                inScope,
                Collections.unmodifiableList(copy),
                new Query(),
                Map.of(),
                null,
                Duration.ZERO,
                Set.of());
    }

    /**
     * Returns whether the call needs the project of the client.
     *
     * @return whether it does
     */
    public boolean needsProject() {
        return inScope && route.needs("proj_id");
    }

    /**
     * Returns whether the call needs the environment of the client.
     *
     * @return whether it does
     */
    public boolean needsEnvironment() {
        return inScope && route.needs("env_id");
    }

    /**
     * Returns this call of the facts API as one that goes through the PDP container.
     *
     * @return the new call, which needs no scope
     * @throws IllegalStateException if it is not a call of the facts API
     */
    public Call throughPdp() {
        return new Call(route.throughPdp(), false, keys, query, headers, body, syncWait, secrets);
    }

    /**
     * Returns this call with the keys of a scope before its own.
     *
     * @param scope the project, or the project and the environment
     * @return the new call
     */
    public Call withScope(List<String> scope) {
        List<@Nullable String> all = new ArrayList<>(scope);
        all.addAll(keys);
        List<@Nullable String> copy = Collections.unmodifiableList(all);
        return new Call(route, false, copy, query, headers, body, syncWait, secrets);
    }

    /**
     * Returns this call with other query parameters.
     *
     * @param value the query parameters
     * @return the new call
     */
    public Call withQuery(Query value) {
        return new Call(route, inScope, keys, value, headers, body, syncWait, secrets);
    }

    /**
     * Returns this call with more headers. Use {@link #withBearer} for a token.
     *
     * @param more the headers, which replace those of the same name
     * @return the new call
     */
    public Call withHeaders(Map<String, String> more) {
        Map<String, String> all = new HashMap<>(headers);
        all.putAll(more);
        Map<String, String> copy = Map.copyOf(all);
        return new Call(route, inScope, keys, query, copy, body, syncWait, secrets);
    }

    /**
     * Returns this call with a bearer token in place of the API key of the client. No exception
     * shows the token.
     *
     * @param name what the token is, for the error
     * @param token the token
     * @return the new call
     * @throws IllegalArgumentException if a header cannot hold the token. The message does not
     *     quote it.
     */
    public Call withBearer(String name, String token) {
        String checked = Secret.of(name, token).reveal();
        return withHeaders(Map.of("Authorization", "Bearer " + checked))
                .withSecrets(List.of(checked));
    }

    /**
     * Returns this call with credentials that no exception shows, also if the server sends them
     * back. This does not send them: the body or a header does.
     *
     * <p>Each one is removed at any length, unless it is blank. For one with a scheme, such as
     * {@code Bearer x}, the part after the scheme is also removed by itself, at any length.
     *
     * @param more the credentials. For a user name and password, give the password by itself too.
     * @return the new call
     */
    public Call withSecrets(Collection<String> more) {
        return withSecrets(more, secret -> !secret.isBlank());
    }

    /**
     * Returns this call with values that can hold a credential but are mostly ordinary text, such
     * as the headers that a mapping rule matches. No exception shows those of 8 characters or more.
     * For one with a scheme, such as {@code Bearer x}, this also holds for the part after the
     * scheme. A shorter value stays, because removing a {@code 1} would garble an error.
     *
     * @param more the values
     * @return the new call
     */
    public Call withPossibleSecrets(Collection<String> more) {
        return withSecrets(more, value -> !value.isBlank() && Redactor.isLongEnough(value));
    }

    private Call withSecrets(Collection<String> more, Predicate<String> isHidden) {
        Set<String> all = new HashSet<>(secrets);
        for (String secret : more) {
            if (isHidden.test(secret)) all.add(secret);
            Matcher withScheme = WITH_SCHEME.matcher(secret);
            if (withScheme.matches() && isHidden.test(withScheme.group(1))) {
                all.add(withScheme.group(1));
            }
        }
        Set<String> copy = Set.copyOf(all);
        return new Call(route, inScope, keys, query, headers, body, syncWait, copy);
    }

    /**
     * Returns this call with a JSON body.
     *
     * @param json the body
     * @return the new call
     */
    public Call withBody(String json) {
        return new Call(route, inScope, keys, query, headers, json, syncWait, secrets);
    }

    /**
     * Returns this call with time for the server to wait before it answers, for a change to reach
     * the PDP or for a task to end. This only extends the time limit. The call also needs the
     * header or the query parameter that asks the server to wait.
     *
     * @param value the time to add to the timeout
     * @return the new call
     */
    public Call withSyncWait(Duration value) {
        return new Call(route, inScope, keys, query, headers, body, value, secrets);
    }

    /**
     * Returns the time limit of the whole call.
     *
     * @param timeout the timeout of the client
     * @return the timeout and the wait for the server
     */
    public Duration timeLimit(Duration timeout) {
        // Two very long durations could overflow.
        return capped(timeout).plus(capped(syncWait));
    }

    /** Returns the operation only, because the other parts can hold credentials. */
    @Override
    public String toString() {
        return "Call[" + route.operation() + "]";
    }

    private static Duration capped(Duration value) {
        return value.compareTo(LONGEST) > 0 ? LONGEST : value;
    }
}
