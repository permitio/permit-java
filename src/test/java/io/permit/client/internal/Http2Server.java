package io.permit.client.internal;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * An HTTP/2 server over TLS that a test controls frame by frame. It does not decode the request
 * headers, so a test tells requests apart by their body. A client that does not ask for HTTP/2 gets
 * HTTP/1.1, where a request has stream 0 and a reset closes the connection.
 */
final class Http2Server implements AutoCloseable {
    /** The stream of a request that came with HTTP/1.1. */
    static final int HTTP_1 = 0;

    static final int INTERNAL_ERROR = 2;
    static final int CANCEL = 8;

    private static final Pattern CONTENT_LENGTH = Pattern.compile("(?i)content-length: *([0-9]+)");
    private static final int DATA = 0;
    private static final int HEADERS = 1;
    private static final int RST_STREAM = 3;
    private static final int SETTINGS = 4;
    private static final int PING = 6;
    private static final int GOAWAY = 7;
    private static final int WINDOW_UPDATE = 8;
    private static final int END_STREAM = 1;
    private static final int ACK = 1;
    private static final int END_HEADERS = 4;
    private static final int PREFACE_LENGTH = 24;

    /** Answers a complete request. It runs on the thread that reads the connection. */
    @FunctionalInterface
    interface Handler {
        void handle(Connection connection, int stream, String body) throws IOException;
    }

    private final SSLServerSocket server;
    private final Handler handler;
    private final int maxStreams;
    private final Set<Connection> open = ConcurrentHashMap.newKeySet();
    private final AtomicInteger connections = new AtomicInteger();

    Http2Server(SSLContext tls, int maxStreams, Handler handler) throws IOException {
        this.handler = handler;
        this.maxStreams = maxStreams;
        server =
                (SSLServerSocket)
                        tls.getServerSocketFactory()
                                .createServerSocket(0, 1000, InetAddress.getLoopbackAddress());
        SSLParameters parameters = server.getSSLParameters();
        parameters.setApplicationProtocols(new String[] {"h2", "http/1.1"});
        server.setSSLParameters(parameters);
        start(this::accept);
    }

    String url() {
        return "https://localhost:" + server.getLocalPort();
    }

    int connections() {
        return connections.get();
    }

    int openConnections() {
        return open.size();
    }

    @Override
    public void close() throws IOException {
        server.close();
        closeConnections();
    }

    void closeConnections() throws IOException {
        for (Connection connection : open) connection.close();
    }

    private static void start(Runnable task) {
        Thread thread = new Thread(task, "http2-server");
        thread.setDaemon(true);
        thread.start();
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Connection connection = new Connection((SSLSocket) server.accept());
                open.add(connection);
                start(connection::serve);
            } catch (IOException e) {
                return;
            }
        }
    }

    final class Connection {
        final int number = connections.incrementAndGet();
        private final SSLSocket socket;
        private final Map<Integer, ByteArrayOutputStream> bodies = new ConcurrentHashMap<>();
        private DataOutputStream out;
        private boolean http2;

        Connection(SSLSocket socket) {
            this.socket = socket;
        }

        void reply(int stream, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            if (stream == 0) {
                write(status, bytes.length, body);
                return;
            }
            headers(stream, status);
            frame(DATA, END_STREAM, stream, bytes);
        }

        /** Sends only the status. The body never comes. */
        void headers(int stream, int status) throws IOException {
            if (stream == 0) {
                write(status, 1, "");
                return;
            }
            byte[] digits = Integer.toString(status).getBytes(StandardCharsets.US_ASCII);
            // A literal value for the name with index 8, which is ":status".
            frame(
                    HEADERS,
                    END_HEADERS,
                    stream,
                    new byte[] {8, (byte) digits.length, digits[0], digits[1], digits[2]});
        }

        void reset(int stream, int code) throws IOException {
            if (stream == 0) close();
            else frame(RST_STREAM, 0, stream, integers(code));
        }

        /** Tells the client that the server did not and will not act on streams after this one. */
        void goAway(int lastStream) throws IOException {
            if (http2) frame(GOAWAY, 0, 0, integers(lastStream, 0));
        }

        void close() throws IOException {
            socket.close();
        }

        private synchronized void write(int status, int length, String body) throws IOException {
            String head = "HTTP/1.1 " + status + " Any\r\nContent-Length: " + length + "\r\n\r\n";
            out.write((head + body).getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        private byte[] integers(int... values) {
            byte[] bytes = new byte[values.length * Integer.BYTES];
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            for (int value : values) buffer.putInt(value);
            return bytes;
        }

        private synchronized void frame(int type, int flags, int stream, byte[] payload)
                throws IOException {
            out.writeByte(payload.length >> 16);
            out.writeShort(payload.length);
            out.writeByte(type);
            out.writeByte(flags);
            out.writeInt(stream);
            out.write(payload);
            out.flush();
        }

        private void serve() {
            try (socket) {
                socket.setTcpNoDelay(true);
                socket.startHandshake();
                out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                DataInputStream in =
                        new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                http2 = socket.getApplicationProtocol().equals("h2");
                while (!http2) readHttp1(in);
                in.readFully(new byte[PREFACE_LENGTH]);
                byte[] settings = new byte[6];
                ByteBuffer.wrap(settings).putShort((short) 3).putInt(maxStreams);
                frame(SETTINGS, 0, 0, settings);
                // Room for all request bodies of a test.
                frame(WINDOW_UPDATE, 0, 0, integers(1 << 30));
                while (true) read(in);
            } catch (IOException e) {
                // The client or the test closed the connection.
            } finally {
                open.remove(this);
            }
        }

        private void readHttp1(DataInputStream in) throws IOException {
            StringBuilder head = new StringBuilder();
            while (head.indexOf("\r\n\r\n") < 0) head.append((char) in.readUnsignedByte());
            Matcher length = CONTENT_LENGTH.matcher(head);
            byte[] body = new byte[length.find() ? Integer.parseInt(length.group(1)) : 0];
            in.readFully(body);
            handler.handle(this, 0, new String(body, StandardCharsets.UTF_8));
        }

        private void read(DataInputStream in) throws IOException {
            int length = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
            int type = in.readUnsignedByte();
            int flags = in.readUnsignedByte();
            int stream = in.readInt() & Integer.MAX_VALUE;
            byte[] payload = in.readNBytes(length);
            switch (type) {
                case SETTINGS -> {
                    if ((flags & ACK) == 0) frame(SETTINGS, ACK, 0, new byte[0]);
                }
                case PING -> {
                    if ((flags & ACK) == 0) frame(PING, ACK, 0, payload);
                }
                case RST_STREAM -> bodies.remove(stream);
                case HEADERS, DATA -> {
                    ByteArrayOutputStream body =
                            bodies.computeIfAbsent(stream, id -> new ByteArrayOutputStream());
                    if (type == DATA) body.writeBytes(payload);
                    if ((flags & END_STREAM) != 0) {
                        bodies.remove(stream);
                        handler.handle(this, stream, body.toString(StandardCharsets.UTF_8));
                    }
                }
                default -> {}
            }
        }
    }
}
