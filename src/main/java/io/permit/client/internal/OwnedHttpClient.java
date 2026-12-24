package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.net.http.HttpClient;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLContext;

/**
 * An {@link HttpClient} that the SDK created and can close.
 *
 * <p>Java 21 added {@code HttpClient.shutdownNow()}. Before that, the client ends only after it is
 * garbage collected, and keeps idle connections for up to 20 minutes. Its selector thread also
 * ends, and closes every connection, when it is interrupted. The JDK does not expose that thread,
 * so on Java 17 to 20 this class creates the client in a thread group of its own and finds the
 * thread there. If a JDK has no such thread, the client still ends when it is garbage collected.
 */
final class OwnedHttpClient implements AutoCloseable {
    private static final boolean HAS_SHUTDOWN = Runtime.version().feature() >= 21;
    private static final String THREAD_NAME = "permit-http-";
    private static final int MIN_THREADS = 4;
    private static final Object GROUP_LOCK = new Object();
    private static final AtomicInteger THREADS = new AtomicInteger();

    private final HttpClient client;
    private final ExecutorService executor;
    private final Set<Thread> selectorThreads;

    OwnedHttpClient(@Nullable SSLContext tls) {
        // The default executor starts a thread for every task that finds no idle one, which costs
        // several times more CPU under load. A few threads are enough, as no task waits for a
        // reply.
        int threads = Math.max(MIN_THREADS, Runtime.getRuntime().availableProcessors());
        ThreadPoolExecutor pool =
                new ThreadPoolExecutor(
                        threads,
                        threads,
                        10,
                        TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(),
                        OwnedHttpClient::newThread);
        pool.allowCoreThreadTimeOut(true);
        executor = pool;
        HttpClient.Builder builder =
                HttpClient.newBuilder()
                        .executor(executor)
                        // The API key must not follow a redirect to another host.
                        .followRedirects(HttpClient.Redirect.NEVER);
        if (tls != null) builder.sslContext(tls);
        if (HAS_SHUTDOWN) {
            client = builder.build();
            selectorThreads = Set.of();
            return;
        }
        synchronized (GROUP_LOCK) {
            Set<Thread> before = Group.threads();
            client = Group.create(builder);
            Set<Thread> added = Group.threads();
            added.removeAll(before);
            selectorThreads = added;
        }
    }

    private static Thread newThread(Runnable task) {
        // Without the inheritable thread locals of the caller, which can hold data of a request.
        String name = THREAD_NAME + THREADS.incrementAndGet();
        Thread thread = new Thread(null, task, name, 0, false);
        thread.setDaemon(true);
        return thread;
    }

    HttpClient get() {
        return client;
    }

    @Override
    public void close() {
        if (HAS_SHUTDOWN) {
            shutdownNow(client);
        } else {
            selectorThreads.forEach(Thread::interrupt);
        }
        executor.shutdown();
    }

    private static void shutdownNow(HttpClient client) {
        try {
            HttpClient.class.getMethod("shutdownNow").invoke(client);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot shut down the HTTP client", e);
        }
    }

    /** One thread group for all clients, because Java 17 never frees a group. */
    private static final class Group {
        private static final ThreadGroup GROUP = new ThreadGroup(root(), "permit-http");

        /**
         * Returns the group that holds all others. The group of the calling thread can be a daemon
         * group, which Java 17 destroys with the groups in it when its last thread ends.
         */
        private static ThreadGroup root() {
            ThreadGroup root = Thread.currentThread().getThreadGroup();
            for (ThreadGroup up = root.getParent(); up != null; up = up.getParent()) root = up;
            return root;
        }

        static HttpClient create(HttpClient.Builder builder) {
            // A new thread takes the group of the thread that creates it.
            FutureTask<HttpClient> task = new FutureTask<>(builder::build);
            Thread creator = new Thread(GROUP, task, THREAD_NAME + "create");
            creator.start();
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        return task.get();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    } catch (ExecutionException e) {
                        throw new IllegalStateException("Cannot create the HTTP client", e);
                    }
                }
            } finally {
                if (interrupted) Thread.currentThread().interrupt();
            }
        }

        static Set<Thread> threads() {
            Thread[] threads = new Thread[GROUP.activeCount() + 16];
            int count = GROUP.enumerate(threads);
            Set<Thread> found = new HashSet<>(Arrays.asList(threads).subList(0, count));
            // Executor threads of other clients, which start in this group at any time.
            found.removeIf(thread -> thread.getName().startsWith(THREAD_NAME));
            return found;
        }
    }
}
