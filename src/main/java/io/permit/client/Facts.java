package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.json.JsonInput;

import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * Sends the calls of the facts API, to the Permit API or through the PDP container. It takes each
 * call as one to the API, made with {@link Call#inScope}.
 */
final class Facts {
    /** The writes that the PDP container waits for. It ignores the headers on any other. */
    static final Set<String> WAITING =
            Set.of(
                    "assign_role",
                    "assign_role_to_user",
                    "create_relationship_tuple",
                    "create_resource_instance",
                    "create_tenant",
                    "create_user",
                    "replace_user",
                    "unassign_role",
                    "unassign_role_from_user",
                    "update_resource_instance",
                    "update_user");

    private final Caller caller;
    private final boolean throughPdp;
    private final boolean otherScope;
    private final @Nullable SyncWait clientWait;
    private final @Nullable SyncWait wait;

    private Facts(
            Caller caller,
            boolean throughPdp,
            boolean otherScope,
            @Nullable SyncWait clientWait,
            @Nullable SyncWait wait) {
        this.caller = caller;
        this.throughPdp = throughPdp;
        this.otherScope = otherScope;
        this.clientWait = clientWait;
        this.wait = wait;
    }

    static Facts toApi(Caller api) {
        return new Facts(api, false, false, null, null);
    }

    /**
     * Returns facts that go through the PDP container.
     *
     * @param pdp sends to the PDP, with the timeout of the API, because the container sends each
     *     call on to the API
     * @param otherScope whether the client came from {@link Permit#withScope}. Every call then
     *     throws, because the PDP would use its own environment and not the one of the client.
     * @param wait the wait of every write that can wait, or null for that of the container
     */
    static Facts throughPdp(Caller pdp, boolean otherScope, @Nullable SyncWait wait) {
        return new Facts(pdp, true, otherScope, wait, null);
    }

    /**
     * Returns facts with a wait, for a copy of a service. The copy refuses calls that cannot wait.
     *
     * @throws IllegalStateException if facts do not go through the PDP
     */
    Facts waitForSync(SyncWait value) {
        if (!throughPdp) {
            throw new IllegalStateException(
                    "Only the PDP container waits for sync. Set factsViaPdp on the builder");
        }
        return new Facts(caller, true, otherScope, clientWait, value.withDefaults(clientWait));
    }

    /** Sends a call whose reply has a value. */
    <T> T call(Call call, JsonInput.Decoder<T> decoder) {
        return caller.call(prepare(call), decoder);
    }

    /** Sends a call whose reply has a value, and returns the status of the reply too. */
    <T> Caller.Answer<T> callWithStatus(Call call, JsonInput.Decoder<T> decoder) {
        return caller.callWithStatus(prepare(call), decoder);
    }

    /** Sends a call whose reply has no value. */
    void run(Call call) {
        caller.run(prepare(call));
    }

    /** Reads one page of a list. */
    <T> Page<T> list(Call call, ListOptions options, JsonInput.Decoder<T> item) {
        return caller.list(prepare(call), options, item);
    }

    /** Returns all items of a list. Only reading them sends requests. */
    <T> Paged<T> all(Call call, int maxPerPage, ListOptions options, JsonInput.Decoder<T> item) {
        return caller.all(prepare(call), maxPerPage, options, item);
    }

    private Call prepare(Call call) {
        String operation = call.route().operation();
        if (otherScope) {
            throw new IllegalStateException(
                    operation
                            + " cannot use the scope of withScope, because facts go through the"
                            + " PDP, which acts on the environment of its own API key. Use a client"
                            + " without factsViaPdp for another scope");
        }
        boolean canWait = WAITING.contains(operation);
        if (wait != null && !canWait) {
            throw new IllegalStateException(
                    "The PDP does not wait for "
                            + operation
                            + ". Call it on the service without waitForSync");
        }
        if (!throughPdp) return call;
        Call proxied = call.throughPdp();
        SyncWait used = wait == null ? clientWait : wait;
        if (used == null || !canWait) return proxied;
        return proxied.withHeaders(used.headers()).withSyncWait(used.timeout());
    }
}
