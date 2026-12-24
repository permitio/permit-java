package io.permit.sdk;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A loopback server that records each request as it was sent and returns a fixed reply. */
public final class WireServer implements AutoCloseable {
    /** A recorded request. The target is the path and query, still percent-encoded. */
    public record Sent(String method, String target, String body) {}

    public final List<Sent> requests = new CopyOnWriteArrayList<>();
    public volatile String response = "{}";
    public volatile long delayMillis = 0;
    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    public WireServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::reply);
        server.setExecutor(executor);
        server.start();
    }

    private void reply(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
            String target = exchange.getRequestURI().toString();
            requests.add(new Sent(exchange.getRequestMethod(), target, body));
            Thread.sleep(delayMillis);
            byte[] bytes = response.getBytes(UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Returns a builder for a client of this server, scoped to {@code project} and {@code env}. */
    public PermitConfig.Builder config() {
        return new PermitConfig.Builder("sample-only")
                .withApiUrl(url())
                .withPdpAddress(url())
                .withContext(
                        new PermitContext.Builder()
                                .withEnvironment("org", "project", "env")
                                .build());
    }

    /** Returns the only recorded request. */
    public Sent only() {
        if (requests.size() != 1) {
            throw new AssertionError("Expected one request, got " + requests);
        }
        return requests.get(0);
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
