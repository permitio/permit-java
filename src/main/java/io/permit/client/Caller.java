package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Endpoint;
import io.permit.client.internal.ErrorBody;
import io.permit.client.internal.HttpTransport;
import io.permit.client.internal.NoReplyException;
import io.permit.client.internal.Query;
import io.permit.client.internal.Reply;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonPage;

import org.jspecify.annotations.Nullable;

import java.net.HttpURLConnection;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;

/**
 * Sends the calls of one client to one server, fills in the scope, and turns each failure into a
 * public exception.
 */
final class Caller {
    /** The most items that almost every list accepts for a page. */
    static final int MAX_PER_PAGE = 100;

    private final HttpTransport transport;
    private final Endpoint endpoint;
    private final Duration timeout;
    private final ScopeSource scope;
    private final Failures failures;

    Caller(HttpTransport transport, Endpoint endpoint, Duration timeout, ScopeSource scope) {
        this.transport = transport;
        this.endpoint = endpoint;
        this.timeout = timeout;
        this.scope = scope;
        this.failures = new Failures(endpoint, InstantSource.system());
    }

    /** Fails if the client is closed, for a call that has nothing to send. */
    void requireOpen() {
        transport.requireOpen();
    }

    /** The value of a reply, and its status, for a call whose status means something. */
    record Answer<T>(T value, int status) {}

    /** Sends a call whose reply has a value. */
    <T> T call(Call call, JsonInput.Decoder<T> decoder) {
        return callWithStatus(call, decoder).value();
    }

    /** Sends a call whose reply has a value, and returns the status of the reply too. */
    <T> Answer<T> callWithStatus(Call call, JsonInput.Decoder<T> decoder) {
        Reply reply = send(call);
        return new Answer<>(read(call, reply, decoder), reply.status());
    }

    /**
     * Sends one of several requests that make up one call of the application. They share the time
     * limit, and a close between them is a lost connection. Use {@link #requireOpen} before the
     * first. Only for calls without a scope, because a scope lookup would get the full limit again.
     *
     * @param start the {@link System#nanoTime} at which the call began
     */
    <T> T callSince(long start, Call call, JsonInput.Decoder<T> decoder) {
        return read(call, send(call, start), decoder);
    }

    private <T> T read(Call call, Reply reply, JsonInput.Decoder<T> decoder) {
        try {
            return reply.read(decoder);
        } catch (JsonFormatException e) {
            throw failures.without(call.secrets()).unexpectedReply(call.route(), reply, e);
        }
    }

    /** Sends a call whose reply has no value. */
    void run(Call call) {
        send(call);
    }

    /** Reads one page of a list. */
    <T> Page<T> list(Call call, ListOptions options, JsonInput.Decoder<T> item) {
        Query query = new Query(call.query()).add("page", Integer.toString(options.page()));
        Integer perPage = options.perPage();
        if (perPage != null) query.add("per_page", Integer.toString(perPage));
        JsonPage<T> data = call(call.withQuery(query), JsonInput.page(item));
        return new Page<>(data.items(), options.page(), data.totalCount());
    }

    /** Returns all items of a list. Only reading them sends requests. */
    <T> Paged<T> all(Call call, int maxPerPage, ListOptions options, JsonInput.Decoder<T> item) {
        return new Paged<>(page -> list(call, page, item), maxPerPage, options);
    }

    private Reply send(Call call) {
        // A close after this ends the call as a lost connection, also between its two requests.
        requireOpen();
        return send(call, System.nanoTime());
    }

    private Reply send(Call call, long start) {
        Route route = call.route();
        Duration limit = call.timeLimit(timeout);
        Call scoped = call;
        if (call.needsProject()) {
            scoped = call.withScope(scopeOf(call, scope.get(transport, limit)));
        }
        Duration left = limit.minusNanos(System.nanoTime() - start);
        if (left.isNegative()) throw failures.timeout(route, limit);
        Reply reply;
        try {
            reply = transport.send(endpoint, scoped, left);
        } catch (NoReplyException e) {
            throw failures.without(call.secrets()).noReply(route, e, limit);
        }
        if (reply.isSuccess() || isDeletedBefore(call, reply)) return reply;
        throw failures.without(call.secrets()).errorReply(route, reply);
    }

    /**
     * Returns whether a DELETE finds no object because an earlier request of the same call may have
     * deleted it. Without a body, the path names all that can be missing.
     */
    private static boolean isDeletedBefore(Call call, Reply reply) {
        return reply.status() == HttpURLConnection.HTTP_NOT_FOUND
                && reply.isAfterUnclearFailure()
                && call.route().method().equals("DELETE")
                && call.body() == null
                && namesMissingObject(ErrorBody.parse(reply.errorText()));
    }

    /**
     * Returns whether a 404 is the API's own. A gateway, or a server without this path, can answer
     * 404 too, also with a message in JSON. The API gives no code for a user that is not in the
     * tenant.
     */
    private static boolean namesMissingObject(ErrorBody error) {
        if (error.code() != null) return error.code().equals("NOT_FOUND");
        return error.message() != null
                && error.message().startsWith("No such user found under tenant ");
    }

    private static List<String> scopeOf(Call call, Scope scope) {
        String project = require(call, "project", scope.project());
        if (!call.needsEnvironment()) return List.of(project);
        return List.of(project, require(call, "environment", scope.environment()));
    }

    private static String require(Call call, String what, @Nullable String key) {
        if (key != null) return key;
        throw new IllegalStateException(
                call.route().operation()
                        + " needs the "
                        + what
                        + ", and neither the API key nor the scope of this client has one. Use"
                        + " withScope to choose it");
    }
}
