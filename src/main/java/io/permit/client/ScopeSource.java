package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Endpoint;
import io.permit.client.internal.HttpTransport;
import io.permit.client.internal.NoReplyException;
import io.permit.client.internal.NoReplyException.Reason;
import io.permit.client.internal.Reply;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.InstantSource;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The scope of a client: a given one, or that of its API key. The first call that needs the scope
 * of the key looks it up, and the calls that come meanwhile wait for that request. A lookup that
 * fails is not kept.
 */
final class ScopeSource {
    private static final Route ROUTE = new Route("get_api_key_scope", "GET", "/v2/api-key/scope");

    private final Endpoint api;
    private final Failures failures;
    private final Object lock = new Object();
    private @Nullable Scope known;
    private @Nullable CompletableFuture<Outcome> lookup;

    private ScopeSource(Endpoint api, @Nullable Scope known) {
        this.api = api;
        this.failures = new Failures(api, InstantSource.system());
        this.known = known;
    }

    static ScopeSource ofKey(Endpoint api) {
        return new ScopeSource(api, null);
    }

    /**
     * Returns the source of a given scope.
     *
     * @throws IllegalArgumentException if the project or the environment cannot be in a path
     */
    static ScopeSource of(Endpoint api, String project, @Nullable String environment) {
        Route.checkKey("project", project);
        if (environment != null) Route.checkKey("environment", environment);
        return new ScopeSource(api, new Scope(project, environment));
    }

    /**
     * How a lookup ended, for the calls that waited for it. Without a reply and a failure, the end
     * concerns only the call that sent the lookup, such as an interrupt.
     *
     * @param retryIn the wait before another attempt, if that call had no time left for it
     */
    private record Outcome(
            @Nullable Reply reply, @Nullable NoReplyException failure, @Nullable Duration retryIn) {
        static final Outcome OF_ONE_CALL = new Outcome(null, null, null);

        /** Returns whether a call with this much time left ends in the same way. */
        boolean isFor(Duration left) {
            if (reply == null && failure == null) return false;
            return retryIn == null || retryIn.compareTo(left) >= 0;
        }

        Reply get() throws NoReplyException {
            if (failure != null) throw failure;
            return Objects.requireNonNull(reply);
        }
    }

    /** Returns the scope, and waits for it no longer than the timeout. */
    Scope get(HttpTransport transport, Duration timeout) {
        Duration limit = Call.of(ROUTE).timeLimit(timeout);
        long start = System.nanoTime();
        while (true) {
            CompletableFuture<Outcome> own = null;
            CompletableFuture<Outcome> current;
            synchronized (lock) {
                if (known != null) return known;
                if (lookup == null) {
                    own = new CompletableFuture<>();
                    lookup = own;
                }
                current = lookup;
            }
            Duration left = limit.minusNanos(System.nanoTime() - start);
            try {
                if (own != null) return lookUp(own, transport, left);
                Outcome outcome = transport.await(current, left);
                left = limit.minusNanos(System.nanoTime() - start);
                if (outcome.isFor(left)) return read(outcome.get());
            } catch (NoReplyException e) {
                throw failures.noReply(ROUTE, e, limit);
            }
        }
    }

    /**
     * Sends the lookup and shares its reply, its lost connection or a proxy that asks for a
     * password. Any other end, such as an interrupt, concerns only this call, and makes the others
     * try again. So does a failure that this call had no time to try again after, for those that
     * have the time.
     */
    private Scope lookUp(CompletableFuture<Outcome> own, HttpTransport transport, Duration left)
            throws NoReplyException {
        AtomicReference<@Nullable Duration> retryIn = new AtomicReference<>();
        Outcome outcome = Outcome.OF_ONE_CALL;
        Scope scope = null;
        try {
            Reply reply = transport.send(api, Call.of(ROUTE), left, retryIn::set);
            outcome = new Outcome(reply, null, retryIn.get());
            scope = read(reply);
            return scope;
        } catch (NoReplyException e) {
            if (e.reason() == Reason.CONNECTION || e.reason() == Reason.PROXY_PASSWORD) {
                outcome = new Outcome(null, e, retryIn.get());
            }
            throw e;
        } finally {
            finish(scope);
            own.complete(outcome);
        }
    }

    private void finish(@Nullable Scope scope) {
        synchronized (lock) {
            known = scope;
            lookup = null;
        }
    }

    private static Scope decode(JsonInput in) {
        String environment = null;
        String organization = null;
        String project = null;
        in.beginObject("APIKeyScopeRead");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "environment_id" -> environment = in.nullable(JsonInput::string);
                case "organization_id" -> organization = in.read(JsonInput::string);
                case "project_id" -> project = in.nullable(JsonInput::string);
                default -> in.skip();
            }
        }
        in.endObject();
        try {
            Route.checkKey("organization_id", organization);
            if (project != null || environment != null) Route.checkKey("project_id", project);
            if (environment != null) Route.checkKey("environment_id", environment);
        } catch (IllegalArgumentException e) {
            throw new JsonFormatException("APIKeyScopeRead: " + e.getMessage());
        }
        return new Scope(project, environment);
    }

    private Scope read(Reply reply) {
        if (!reply.isSuccess()) throw failures.errorReply(ROUTE, reply);
        try {
            return reply.read(ScopeSource::decode);
        } catch (JsonFormatException e) {
            throw failures.unexpectedReply(ROUTE, reply, e);
        }
    }
}
