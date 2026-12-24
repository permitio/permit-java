package io.permit.client.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A request body that the JDK can send only once. The JDK asks for the length once for each request
 * that it sends, before the headers and also if the body is empty. A second request therefore ends
 * before any of it reaches the server.
 *
 * @param body the body
 * @param used whether the JDK asked for the length
 */
record SingleUseBody(BodyPublisher body, AtomicBoolean used) implements BodyPublisher {
    private static final String RESEND_ALL = "jdk.httpclient.enableAllMethodRetry";
    private static final Properties NET_PROPERTIES = netProperties();

    /**
     * Wraps the body if a system property or {@code conf/net.properties} tells the JDK to resend
     * every method. Otherwise the JDK resends such a request only when the server says that it did
     * not process it, which is safe.
     */
    static BodyPublisher ifNeeded(BodyPublisher body) {
        String setting = System.getProperty(RESEND_ALL);
        if (setting == null) setting = NET_PROPERTIES.getProperty(RESEND_ALL);
        boolean resendsAll =
                setting != null && (setting.isEmpty() || Boolean.parseBoolean(setting));
        return resendsAll ? new SingleUseBody(body, new AtomicBoolean()) : body;
    }

    /** Reads the file with the network settings of the JDK. */
    private static Properties netProperties() {
        Properties properties = new Properties();
        String home = System.getProperty("java.home");
        // A native image has no such directory.
        if (home == null) return properties;
        try (InputStream file = Files.newInputStream(Path.of(home, "conf", "net.properties"))) {
            properties.load(file);
        } catch (IOException | IllegalArgumentException e) {
            // The JDK also goes on without the file, or with what it read before a broken line.
        }
        return properties;
    }

    @Override
    public long contentLength() {
        if (used.compareAndSet(false, true)) return body.contentLength();
        throw new UncheckedIOException(new IOException("The connection was lost"));
    }

    @Override
    public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
        body.subscribe(subscriber);
    }
}
