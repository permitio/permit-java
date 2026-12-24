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
import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;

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
    void closingDoesNotInterruptTheThreadsOfAnotherClient() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        FutureTask<Boolean> task =
                new FutureTask<>(() -> {
                    started.countDown();
                    return closed.await(30, TimeUnit.SECONDS);
                });
        try (OwnedHttpClient other = new OwnedHttpClient(null)) {
            Executor executor = other.get().executor().orElseThrow();
            // The other client starts a thread at the moment when this one is created.
            OwnedHttpClient owned = new OwnedHttpClient(tls(() -> executor.execute(task)));
            started.await();
            owned.close();
            closed.countDown();
            assertTrue(task.get());
        }
    }

    /** Returns TLS settings that run an action when a client that is being created reads them. */
    private static SSLContext tls(Runnable whenRead) throws Exception {
        SSLContext settings = SSLContext.getDefault();
        SSLContextSpi spi =
                new SSLContextSpi() {
                    @Override
                    protected SSLParameters engineGetDefaultSSLParameters() {
                        whenRead.run();
                        return settings.getDefaultSSLParameters();
                    }

                    @Override
                    protected SSLParameters engineGetSupportedSSLParameters() {
                        return settings.getSupportedSSLParameters();
                    }

                    @Override
                    protected void engineInit(
                            KeyManager[] keys, TrustManager[] trust, SecureRandom random) {}

                    @Override
                    protected SSLSocketFactory engineGetSocketFactory() {
                        return settings.getSocketFactory();
                    }

                    @Override
                    protected SSLServerSocketFactory engineGetServerSocketFactory() {
                        return settings.getServerSocketFactory();
                    }

                    @Override
                    protected SSLEngine engineCreateSSLEngine() {
                        return settings.createSSLEngine();
                    }

                    @Override
                    protected SSLEngine engineCreateSSLEngine(String host, int port) {
                        return settings.createSSLEngine(host, port);
                    }

                    @Override
                    protected SSLSessionContext engineGetServerSessionContext() {
                        return settings.getServerSessionContext();
                    }

                    @Override
                    protected SSLSessionContext engineGetClientSessionContext() {
                        return settings.getClientSessionContext();
                    }
                };
        return new SSLContext(spi, settings.getProvider(), settings.getProtocol()) {};
    }

    @Test
    void doesNotKeepTheApplicationRunning() throws Exception {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        try (StubServer server = new StubServer(StubServer.reply(200, "{}"));
                OwnedHttpClient owned = new OwnedHttpClient(null)) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(server.url())).build();
            // The caller starts the first threads, and a thread of an application is no daemon.
            FutureTask<?> send =
                    new FutureTask<>(
                            () -> owned.get().sendAsync(request, BodyHandlers.ofString()).join());
            Thread main = new Thread(send);
            main.setDaemon(false);
            main.start();
            send.get();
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
