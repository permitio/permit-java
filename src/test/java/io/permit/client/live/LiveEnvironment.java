package io.permit.client.live;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import io.permit.client.NotFoundException;
import io.permit.client.Permit;
import io.permit.client.PermitException;
import io.permit.client.internal.StubServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The environment that all scenarios of a run share. The liveTest task runs them in a scratch
 * environment of Permit, and the test task against {@link StandIn}. Nothing is deleted at the end:
 * CI deletes the whole environment. So each scenario needs keys of its own.
 */
final class LiveEnvironment {
    static final LiveEnvironment LIVE =
            Boolean.getBoolean("live") ? scratchEnvironment() : standIn();

    private static final Duration LIMIT = Duration.ofMinutes(2);

    final String project;
    final String id;
    final String key;

    /** A client with the API key of the environment, and no scope of its own. */
    final Permit permit;

    /** A client with the API key of the project. */
    final Permit projectPermit;

    /** The same as {@link #permit}, with the facts sent to the PDP container. */
    final Permit permitViaPdp;

    private final Duration pause;

    private LiveEnvironment(
            String project, String id, String key, Urls urls, Keys keys, Duration pause) {
        this.project = project;
        this.id = id;
        this.key = key;
        this.pause = pause;
        this.permit = client(urls, keys.environment()).build();
        this.permitViaPdp = client(urls, keys.environment()).factsViaPdp(true).build();
        this.projectPermit = client(urls, keys.project()).scope(project, id).build();
    }

    private record Urls(String api, String pdp) {}

    private record Keys(String environment, String project) {
        @Override
        public String toString() {
            return "Keys";
        }
    }

    private static Permit.Builder client(Urls urls, String apiKey) {
        return Permit.builder().apiKey(apiKey).apiUrl(urls.api()).pdpUrl(urls.pdp());
    }

    private static LiveEnvironment scratchEnvironment() {
        String pdp =
                Optional.ofNullable(System.getenv("PERMIT_LIVE_PDP_URL"))
                        .orElse("http://127.0.0.1:7766");
        return new LiveEnvironment(
                variable("PERMIT_LIVE_PROJECT_ID"),
                variable("PERMIT_LIVE_ENV_ID"),
                variable("PERMIT_LIVE_ENV_KEY"),
                new Urls(variable("PERMIT_LIVE_API_URL"), pdp),
                new Keys(variable("PERMIT_LIVE_ENV_API_KEY"), variable("PERMIT_LIVE_PROJECT_KEY")),
                Duration.ofSeconds(2));
    }

    private static String variable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Set " + name);
        return value;
    }

    private static LiveEnvironment standIn() {
        try {
            var server = new StubServer(new StandIn(Path.of("api-specs/specs/control-plane.json")));
            return new LiveEnvironment(
                    StandIn.PROJECT,
                    StandIn.ENVIRONMENT,
                    StandIn.ENVIRONMENT_KEY,
                    new Urls(server.url(), server.url()),
                    new Keys(StandIn.API_KEY, StandIn.PROJECT_API_KEY),
                    Duration.ofMillis(1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Repeats a call until its value is as wanted. Permit needs a while until a PDP has a change,
     * and a read can lag behind a write.
     */
    <T> T await(String what, Supplier<T> call, Predicate<T> wanted) {
        long end = System.nanoTime() + LIMIT.toNanos();
        String last;
        do {
            try {
                T value = call.get();
                if (wanted.test(value)) return value;
                last = "the last value was " + value;
            } catch (PermitException e) {
                last = "the last call failed: " + e;
            }
            sleep();
        } while (System.nanoTime() < end);
        return fail(what + " did not happen in " + LIMIT + "; " + last);
    }

    /** Waits until a get no longer finds what was deleted. */
    void awaitGone(String what, Supplier<?> get) {
        long end = System.nanoTime() + LIMIT.toNanos();
        while (System.nanoTime() < end) {
            try {
                get.get();
            } catch (NotFoundException e) {
                return;
            }
            sleep();
        }
        assertThrows(NotFoundException.class, get::get, what + " is still there");
    }

    private void sleep() {
        try {
            Thread.sleep(pause.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
