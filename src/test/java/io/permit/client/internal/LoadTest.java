package io.permit.client.internal;

import com.sun.management.OperatingSystemMXBean;

import io.permit.client.internal.json.JsonInput;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLContext;

/**
 * Measures {@link HttpTransport}. The server runs in its own process and takes 5 ms per request.
 * With {@code --args=short} it runs one round, and with {@code --args=https} it compares the
 * versions of HTTP instead. docs/http-client.md has the results.
 */
final class LoadTest {
    private static final System.Logger LOGGER = System.getLogger("io.permit.client");
    private static final int CALLERS = 200;
    private static final int WARM_UP = 100;
    private static final int CALLS = 300;
    private static final int IDLE_ROUNDS = 5;

    /** A closed connection keeps its local port for a while, and macOS has only 16384 of them. */
    private static final int MAX_CONNECTIONS = 2500;

    private static final int MAX_WAITING_PORTS = 5000;
    private static final int FEW_WAITING_PORTS = 1000;
    private static final int DELAY_MILLIS = 5;
    private static final String CHECK =
            "{\"user\":{\"key\":\"user\"},\"action\":\"read\",\"resource\":{\"type\":\"doc\"}}";

    private LoadTest() {}

    /** Sends one check, and throws if the reply is not right. */
    private interface Client extends AutoCloseable {
        void check() throws Exception;

        @Override
        void close();
    }

    public static void main(String[] args) throws Exception {
        List<String> options = List.of(args);
        if (options.contains("serve")) {
            serve();
            return;
        }
        if (options.contains("https")) {
            https();
            return;
        }
        // Rounds of this take about a minute each on a busy machine.
        int rounds = options.contains("short") ? 1 : 3;
        System.out.printf(
                "Java %s, %s %s, %d processors, %d calls for each caller%n| Callers | Client |"
                    + " Calls/s | p50 ms | p99 ms | CPU us | Warm-up connections | New connections"
                    + " | Threads | Failed | Load average |%n| --- | --- | --- | --- | --- | --- |"
                    + " --- | --- | --- | --- | --- |%n",
                Runtime.version(),
                System.getProperty("os.name"),
                System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(),
                CALLS);
        boolean[] kinds =
                Runtime.version().feature() >= 21
                        ? new boolean[] {false, true}
                        : new boolean[] {false};
        for (int round = 1; round <= rounds; round++) {
            for (int callers : new int[] {20, CALLERS}) {
                for (boolean virtual : kinds) {
                    withServer(url -> load(callers, virtual, "HttpTransport", transport(url), url));
                }
            }
        }
        for (int wait : new int[] {0, 50}) {
            withServer(url -> idle(wait, "HttpTransport", transport(url), url));
        }
    }

    /** Compares HTTP/1.1 and HTTP/2 of the JDK client over TLS, with few callers. */
    private static void https() throws Exception {
        Path directory = Files.createTempDirectory("load-test");
        SSLContext tls = TestTls.selfSigned(directory.resolve("keys.p12"));
        ScheduledExecutorService replies = Executors.newScheduledThreadPool(4);
        System.out.printf(
                "Java %s, %d calls for each caller%n| Callers | Protocol | First call ms | p50 ms |"
                        + " p99 ms | Connections | Failed |%n",
                Runtime.version(), CALLS);
        for (int round = 1; round <= 3; round++) {
            for (int callers : new int[] {1, 20}) {
                for (HttpClient.Version version : HttpClient.Version.values()) {
                    try (Http2Server server =
                            new Http2Server(
                                    tls,
                                    100,
                                    (connection, stream, body) ->
                                            replies.schedule(
                                                    () -> {
                                                        connection.reply(stream, 200, "{}");
                                                        return null;
                                                    },
                                                    DELAY_MILLIS,
                                                    TimeUnit.MILLISECONDS))) {
                        compare(callers, version, tls, server);
                    }
                }
            }
        }
        replies.shutdownNow();
    }

    private static void compare(
            int callers, HttpClient.Version version, SSLContext tls, Http2Server server)
            throws Exception {
        HttpClient http = HttpClient.newBuilder().sslContext(tls).version(version).build();
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(server.url() + "/allowed"))
                        .POST(HttpRequest.BodyPublishers.ofString(CHECK))
                        .build();
        Client client =
                client(
                        () -> {
                            int status =
                                    http.send(request, HttpResponse.BodyHandlers.ofString())
                                            .statusCode();
                            if (status != 200) throw new IOException("status " + status);
                        },
                        () -> {});
        long[] first = new long[1];
        run(1, false, client, 1, first);
        run(callers, false, client, WARM_UP, new long[callers * WARM_UP]);
        long[] nanos = new long[callers * CALLS];
        int failed = run(callers, false, client, CALLS, nanos);
        Arrays.sort(nanos);
        System.out.printf(
                "| %d | %s | %.0f | %.2f | %.2f | %d | %d |%n",
                callers,
                version,
                first[0] / 1e6,
                nanos[nanos.length / 2] / 1e6,
                nanos[nanos.length * 99 / 100] / 1e6,
                server.connections(),
                failed);
    }

    private interface Scenario {
        void run(String url) throws Exception;
    }

    /** Runs a scenario with a server of its own, when enough local ports are free. */
    private static void withServer(Scenario scenario) throws Exception {
        int waiting = waitingPorts();
        for (int i = 0; i < 60 && waiting > FEW_WAITING_PORTS; i++) {
            Thread.sleep(2000);
            waiting = waitingPorts();
        }
        if (waiting > FEW_WAITING_PORTS) {
            throw new IllegalStateException(waiting + " local ports are in TIME_WAIT");
        }
        Process server =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-cp",
                                System.getProperty("java.class.path"),
                                LoadTest.class.getName(),
                                "serve")
                        .redirectError(ProcessBuilder.Redirect.INHERIT)
                        .start();
        try {
            scenario.run(server.inputReader().readLine());
        } finally {
            server.destroy();
            server.waitFor();
        }
        waiting = waitingPorts();
        if (waiting > MAX_WAITING_PORTS) {
            throw new IllegalStateException(waiting + " local ports are in TIME_WAIT");
        }
    }

    private static int waitingPorts() throws IOException {
        Process netstat = new ProcessBuilder("netstat", "-an").start();
        return (int)
                netstat.inputReader().lines().filter(line -> line.contains("TIME_WAIT")).count();
    }

    private static void load(int callers, boolean virtual, String name, Client client, String url)
            throws Exception {
        OperatingSystemMXBean system =
                (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        try (client) {
            run(callers, virtual, client, WARM_UP, new long[callers * WARM_UP]);
            int before = connections(url);
            // Asking for the number of connections opens one.
            int warmUp = before - 1;
            long[] nanos = new long[callers * CALLS];
            threads.resetPeakThreadCount();
            long cpu = system.getProcessCpuTime();
            long start = System.nanoTime();
            int failed = run(callers, virtual, client, CALLS, nanos);
            double seconds = (System.nanoTime() - start) / 1e9;
            cpu = system.getProcessCpuTime() - cpu;
            int opened = connections(url) - before - 1;
            Arrays.sort(nanos);
            System.out.printf(
                    "| %d %s | %s | %.0f | %.1f | %.1f | %d | %d | %d | %d | %d | %.0f |%n",
                    callers,
                    virtual ? "virtual" : "platform",
                    name,
                    nanos.length / seconds,
                    nanos[nanos.length / 2] / 1e6,
                    nanos[nanos.length * 99 / 100] / 1e6,
                    cpu / 1000 / nanos.length,
                    warmUp,
                    opened,
                    threads.getPeakThreadCount(),
                    failed,
                    system.getSystemLoadAverage());
        }
    }

    /** Opens 200 connections, closes them all on the server, and sends 200 checks. */
    private static void idle(int waitMillis, String name, Client client, String url)
            throws Exception {
        try (client) {
            int failed = 0;
            for (int round = 0; round < IDLE_ROUNDS; round++) {
                run(CALLERS, false, client, 5, new long[CALLERS * 5]);
                control(url, "/close");
                Thread.sleep(waitMillis);
                failed += run(CALLERS, false, client, 1, new long[CALLERS]);
            }
            System.out.printf(
                    "idle | %2d ms after the server closed | %-16s | %d of %d failed"
                            + " | %d connections%n",
                    waitMillis,
                    name,
                    failed,
                    IDLE_ROUNDS * CALLERS,
                    connections(url) - IDLE_ROUNDS - 1);
        }
    }

    /** Returns how many calls failed. */
    private static int run(int callers, boolean virtual, Client client, int calls, long[] nanos)
            throws Exception {
        AtomicInteger failed = new AtomicInteger();
        AtomicBoolean portsShort = new AtomicBoolean();
        CountDownLatch done = new CountDownLatch(callers);
        ExecutorService pool = virtual ? virtualThreads() : Executors.newFixedThreadPool(callers);
        for (int caller = 0; caller < callers; caller++) {
            int first = caller * calls;
            pool.execute(() -> {
                for (int i = first; i < first + calls; i++) {
                    long start = System.nanoTime();
                    try {
                        client.check();
                    } catch (Exception e) {
                        failed.incrementAndGet();
                        if (noPort(e)) portsShort.set(true);
                    }
                    nanos[i] = System.nanoTime() - start;
                }
                done.countDown();
            });
            // The queue of connections that wait to be accepted is short on macOS.
            if (caller % 20 == 19) Thread.sleep(1);
        }
        done.await();
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        if (portsShort.get()) throw new IllegalStateException("There were no free local ports");
        return failed.get();
    }

    private static boolean noPort(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (String.valueOf(t.getMessage()).contains("assign requested address")) return true;
        }
        return false;
    }

    /** The tests compile for Java 17, which does not have virtual threads. */
    private static ExecutorService virtualThreads() throws ReflectiveOperationException {
        return (ExecutorService)
                Executors.class.getMethod("newVirtualThreadPerTaskExecutor").invoke(null);
    }

    private static Client transport(String url) {
        Endpoint endpoint = Endpoint.pdp("pdpUrl", url, Secret.of("apiKey", "load-test"));
        // The rule of a create, so that no retry hides a failure.
        Call call = Call.of(new Route("check", "POST", "/allowed")).withBody(CHECK);
        HttpTransport transport = HttpTransport.create(new Retries(0, Duration.ZERO), LOGGER, null);
        return client(
                () -> {
                    Reply reply = transport.send(endpoint, call, Duration.ofSeconds(30));
                    reply.read(JsonInput.map(JsonInput::bool));
                },
                transport::close);
    }

    private interface Check {
        void run() throws Exception;
    }

    private static Client client(Check check, Runnable close) {
        return new Client() {
            @Override
            public void check() throws Exception {
                check.run();
            }

            @Override
            public void close() {
                close.run();
            }
        };
    }

    private static void serve() throws Exception {
        StubServer.Handler check =
                StubServer.delayed(DELAY_MILLIS, StubServer.reply(200, "{\"allow\":true}"));
        StubServer[] server = new StubServer[1];
        server[0] =
                new StubServer(
                        (request, out) -> {
                            if (request.line().contains("/allowed")) {
                                return check.handle(request, out);
                            }
                            String count = Integer.toString(server[0].connections());
                            StubServer.reply(200, count, "Connection: close").handle(request, out);
                            if (request.line().contains("/close")) server[0].closeConnections();
                            return false;
                        },
                        false,
                        MAX_CONNECTIONS);
        System.out.println(server[0].url());
        Thread.sleep(Long.MAX_VALUE);
    }

    private static int connections(String url) throws IOException {
        return Integer.parseInt(control(url, "/connections"));
    }

    private static String control(String url, String path) throws IOException {
        try (InputStream in = URI.create(url + path).toURL().openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
