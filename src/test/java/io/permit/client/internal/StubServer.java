package io.permit.client.internal;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** An HTTP/1.1 server on raw sockets, which can stall, cut and delay, and counts what arrives. */
public final class StubServer implements AutoCloseable {
    /** Writes a reply. Returning false closes the connection. */
    @FunctionalInterface
    public interface Handler {
        boolean handle(Request request, OutputStream out) throws IOException, InterruptedException;
    }

    /** A request whose head arrived. The body is shorter than its declared length if it was cut. */
    public record Request(String line, Map<String, String> headers, String body, int connection) {}

    private final ServerSocket server;
    private final Handler fallback;
    private final Queue<Handler> script = new ConcurrentLinkedQueue<>();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private final AtomicInteger connections = new AtomicInteger();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final boolean record;
    private final int maxConnections;
    private final Thread acceptor;

    public StubServer(Handler fallback) throws IOException {
        this(fallback, true, Integer.MAX_VALUE);
    }

    /** Stops listening after the given number of connections. */
    StubServer(Handler fallback, boolean record, int maxConnections) throws IOException {
        this.server = new ServerSocket(0, 1000, InetAddress.getLoopbackAddress());
        this.fallback = fallback;
        this.record = record;
        this.maxConnections = maxConnections;
        this.acceptor = start(this::accept);
    }

    /** Answers the next requests with these handlers, one each, before the fallback. */
    public StubServer then(Handler... handlers) {
        script.addAll(List.of(handlers));
        return this;
    }

    public static Handler reply(int status, String body, String... headers) {
        return (request, out) -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            StringBuilder head = new StringBuilder("HTTP/1.1 " + status + " Status\r\n");
            for (String header : headers) head.append(header).append("\r\n");
            head.append("Content-Length: ").append(bytes.length).append("\r\n\r\n");
            byte[] headBytes = head.toString().getBytes(StandardCharsets.US_ASCII);
            byte[] all = new byte[headBytes.length + bytes.length];
            System.arraycopy(headBytes, 0, all, 0, headBytes.length);
            System.arraycopy(bytes, 0, all, headBytes.length, bytes.length);
            out.write(all);
            return true;
        };
    }

    /** Closes the connection without a reply. */
    public static Handler drop() {
        return (request, out) -> false;
    }

    /** Sends the headers and a part of the body, and closes the connection. */
    public static Handler cut() {
        return (request, out) -> {
            out.write(ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{\"allow\":"));
            return false;
        };
    }

    /** Never replies. */
    public static Handler silent() {
        return (request, out) -> {
            Thread.sleep(60_000);
            return false;
        };
    }

    /** Sends the headers and a part of the body, and then nothing. */
    static Handler stall() {
        return (request, out) -> {
            out.write(ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{\"allow\":"));
            Thread.sleep(60_000);
            return false;
        };
    }

    public static Handler delayed(long millis, Handler next) {
        return (request, out) -> {
            Thread.sleep(millis);
            return next.handle(request, out);
        };
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    public String url() {
        return "http://127.0.0.1:" + server.getLocalPort();
    }

    public List<Request> requests() {
        return requests;
    }

    public int connections() {
        return connections.get();
    }

    public int openConnections() {
        return open.size();
    }

    void closeConnections() throws IOException {
        for (Socket socket : open) socket.close();
    }

    @Override
    public void close() throws IOException {
        server.close();
        try {
            // On Linux the port accepts connections until this thread has left accept().
            acceptor.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeConnections();
    }

    private static Thread start(Runnable task) {
        Thread thread = new Thread(task, "stub-server");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                socket.setTcpNoDelay(true);
                open.add(socket);
                int number = connections.incrementAndGet();
                if (number >= maxConnections) server.close();
                start(() -> serve(socket, number));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket socket, int number) {
        try (socket) {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            Thread handler = Thread.currentThread();
            while (true) {
                Request request = read(in, number);
                if (request == null) return;
                if (record) requests.add(request);
                Handler next = script.poll();
                if (next == null) next = fallback;
                // Notice that the client closed the connection while the handler sleeps.
                Thread watcher = record ? watch(in, socket, handler) : null;
                if (!next.handle(request, socket.getOutputStream())) return;
                if (watcher != null) watcher.join();
            }
        } catch (IOException | InterruptedException e) {
            // The client or the test closed the connection.
        } finally {
            open.remove(socket);
        }
    }

    private Thread watch(InputStream in, Socket socket, Thread handler) {
        Thread watcher =
                new Thread(
                        () -> {
                            try {
                                in.mark(1);
                                if (in.read() < 0) {
                                    open.remove(socket);
                                    handler.interrupt();
                                } else {
                                    in.reset();
                                }
                            } catch (IOException e) {
                                open.remove(socket);
                                handler.interrupt();
                            }
                        },
                        "stub-watcher");
        watcher.setDaemon(true);
        watcher.start();
        return watcher;
    }

    private static Request read(InputStream in, int connection) throws IOException {
        String line = readLine(in);
        if (line == null) return null;
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String header;
        while ((header = readLine(in)) != null && !header.isEmpty()) {
            int colon = header.indexOf(':');
            headers.put(
                    header.substring(0, colon).toLowerCase(Locale.ROOT),
                    header.substring(colon + 1).strip());
        }
        int length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
        byte[] body = in.readNBytes(length);
        return new Request(line, headers, new String(body, StandardCharsets.UTF_8), connection);
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) return null;
            if (c != '\r') line.append((char) c);
        }
        return line.toString();
    }
}
