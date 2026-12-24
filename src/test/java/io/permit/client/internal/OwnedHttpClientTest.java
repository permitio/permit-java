package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Constructor;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.net.ssl.SSLContext;

@Timeout(60)
class OwnedHttpClientTest {
    @Test
    void keepsTheInterruptOfTheThreadThatCreatesIt() {
        Thread.currentThread().interrupt();
        try (OwnedHttpClient owned = new OwnedHttpClient(null)) {
            assertTrue(Thread.interrupted());
            assertNotNull(owned.get());
        }
    }

    /** Java 17 destroys a daemon group, with the groups in it, when its last thread ends. */
    @Test
    @SuppressWarnings("removal")
    void worksAfterTheThreadGroupThatCreatedTheFirstOneIsGone() throws Exception {
        ThreadGroup group = new ThreadGroup("application");
        group.setDaemon(true);
        URL classes = OwnedHttpClient.class.getProtectionDomain().getCodeSource().getLocation();
        // Another class loader, because other tests have created a client with these classes.
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader())) {
            Constructor<?> constructor =
                    loader.loadClass(OwnedHttpClient.class.getName())
                            .getDeclaredConstructor(SSLContext.class);
            constructor.setAccessible(true);
            Callable<Void> createAndClose =
                    () -> {
                        ((AutoCloseable) constructor.newInstance((Object) null)).close();
                        return null;
                    };
            FutureTask<Void> first = new FutureTask<>(createAndClose);
            Thread thread = new Thread(group, first);
            thread.start();
            first.get();
            thread.join();
            while (group.activeCount() > 0) Thread.sleep(10);
            createAndClose.call();
        }
    }

    @Test
    void doesNotKeepTheApplicationRunning() throws Exception {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        try (StubServer server = new StubServer(StubServer.reply(200, "{}"));
                OwnedHttpClient owned = new OwnedHttpClient(null)) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(server.url())).build();
            owned.get().send(request, BodyHandlers.ofString());
            List<Thread> threads =
                    Thread.getAllStackTraces().keySet().stream()
                            .filter(thread -> !before.contains(thread))
                            .filter(thread -> thread.getName().matches("permit-http-[0-9]+"))
                            .toList();
            assertFalse(threads.isEmpty());
            assertTrue(threads.stream().allMatch(Thread::isDaemon), threads.toString());
            // An idle client gives its executor threads back, without being closed.
            for (Thread thread : threads) thread.join(Duration.ofSeconds(30).toMillis());
            assertTrue(threads.stream().noneMatch(Thread::isAlive), threads.toString());
        }
    }
}
