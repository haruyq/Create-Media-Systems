package org.haruyq.mediasystems.platform;

import java.lang.reflect.Method;
import java.net.http.HttpClient;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.Nullable;

/**
 * Java 17 compatible thread, executor, and HTTP client lifecycle helpers.
 * Uses JDK 21 virtual threads reflectively when running on Java 21+, falling back to daemon platform threads on Java 17.
 */
public final class MsThreads {
    private static final AtomicInteger VIRTUAL_FALLBACK_IDS = new AtomicInteger();
    @Nullable
    private static final Method OF_VIRTUAL;
    @Nullable
    private static final Method VIRTUAL_NAME;
    @Nullable
    private static final Method VIRTUAL_START;
    @Nullable
    private static final Method VIRTUAL_UNSTARTED;
    @Nullable
    private static final Method NEW_VIRTUAL_EXECUTOR;

    static {
        Method ofVirtual = null;
        Method virtualName = null;
        Method virtualStart = null;
        Method virtualUnstarted = null;
        Method newVirtualExec = null;
        try {
            ofVirtual = Thread.class.getMethod("ofVirtual");
            Class<?> builderCls = Class.forName("java.lang.Thread$Builder$OfVirtual");
            virtualName = builderCls.getMethod("name", String.class);
            virtualStart = builderCls.getMethod("start", Runnable.class);
            virtualUnstarted = builderCls.getMethod("unstarted", Runnable.class);
            newVirtualExec = Executors.class.getMethod("newVirtualThreadPerTaskExecutor");
        } catch (ReflectiveOperationException ignored) {
            // Running on Java 17..20: fall back to daemon platform threads.
        }
        OF_VIRTUAL = ofVirtual;
        VIRTUAL_NAME = virtualName;
        VIRTUAL_START = virtualStart;
        VIRTUAL_UNSTARTED = virtualUnstarted;
        NEW_VIRTUAL_EXECUTOR = newVirtualExec;
    }

    private MsThreads() {
    }

    public static Thread newDaemon(@Nullable String name, Runnable task) {
        Thread thread = name != null ? new Thread(task, name) : new Thread(task);
        thread.setDaemon(true);
        return thread;
    }

    public static Thread startDaemon(@Nullable String name, Runnable task) {
        Thread thread = newDaemon(name, task);
        thread.start();
        return thread;
    }

    public static Thread startDaemon(Runnable task) {
        return startDaemon(null, task);
    }

    public static Thread newThread(String name, Runnable task) {
        return new Thread(task, name);
    }

    public static Thread startThread(Runnable task) {
        Thread thread = new Thread(task);
        thread.start();
        return thread;
    }

    public static ThreadFactory daemonFactory(String name) {
        return task -> newDaemon(name, task);
    }

    public static ThreadFactory daemonFactory(String prefix, int startIndex) {
        AtomicInteger counter = new AtomicInteger(startIndex);
        return task -> newDaemon(prefix + counter.getAndIncrement(), task);
    }

    public static ThreadFactory daemonFactory(String prefix, int startIndex, int priority) {
        AtomicInteger counter = new AtomicInteger(startIndex);
        return task -> {
            Thread thread = newDaemon(prefix + counter.getAndIncrement(), task);
            thread.setPriority(priority);
            return thread;
        };
    }

    public static Thread startVirtual(Runnable task) {
        return startVirtual(null, task);
    }

    public static Thread startVirtual(@Nullable String name, Runnable task) {
        if (OF_VIRTUAL != null && VIRTUAL_START != null) {
            try {
                Object builder = OF_VIRTUAL.invoke(null);
                if (name != null && VIRTUAL_NAME != null) {
                    builder = VIRTUAL_NAME.invoke(builder, name);
                }
                return (Thread) VIRTUAL_START.invoke(builder, task);
            } catch (ReflectiveOperationException ignored) {
                // Fall through to daemon platform thread.
            }
        }
        return startDaemon(name != null ? name : "CMS-worker-" + VIRTUAL_FALLBACK_IDS.incrementAndGet(), task);
    }

    public static Thread newVirtualUnstarted(Runnable task) {
        if (OF_VIRTUAL != null && VIRTUAL_UNSTARTED != null) {
            try {
                Object builder = OF_VIRTUAL.invoke(null);
                return (Thread) VIRTUAL_UNSTARTED.invoke(builder, task);
            } catch (ReflectiveOperationException ignored) {
                // Fall through.
            }
        }
        return newDaemon("CMS-worker-" + VIRTUAL_FALLBACK_IDS.incrementAndGet(), task);
    }

    public static ExecutorService newVirtualExecutor() {
        if (NEW_VIRTUAL_EXECUTOR != null) {
            try {
                return (ExecutorService) NEW_VIRTUAL_EXECUTOR.invoke(null);
            } catch (ReflectiveOperationException ignored) {
                // Fall through.
            }
        }
        return Executors.newCachedThreadPool(daemonFactory("CMS-worker-", 1));
    }

    /** Java 17 compatible equivalent of JDK 19's {@code ExecutorService.close()}. */
    public static void closeExecutor(ExecutorService executor) {
        boolean terminated = executor.isTerminated();
        if (!terminated) {
            executor.shutdown();
            boolean interrupted = false;
            while (!terminated) {
                try {
                    terminated = executor.awaitTermination(1L, TimeUnit.DAYS);
                } catch (InterruptedException e) {
                    if (!interrupted) {
                        executor.shutdownNow();
                        interrupted = true;
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Try-with-resources friendly wrapper around {@link #newVirtualExecutor()} for Java 17 compatibility. */
    public static ExecutorScope virtualScope() {
        return new ExecutorScope(newVirtualExecutor());
    }

    public static final class ExecutorScope implements AutoCloseable {
        private final ExecutorService executor;

        private ExecutorScope(ExecutorService executor) {
            this.executor = executor;
        }

        public ExecutorService executor() {
            return executor;
        }

        public <T> Future<T> submit(Callable<T> task) {
            return executor.submit(task);
        }

        public Future<?> submit(Runnable task) {
            return executor.submit(task);
        }

        public void shutdownNow() {
            executor.shutdownNow();
        }

        @Override
        public void close() {
            closeExecutor(executor);
        }
    }

    /** Closes {@code client} on Java 21+ where {@link HttpClient} implements {@link AutoCloseable}; no-op on Java 17. */
    public static void closeHttpClient(@Nullable HttpClient client) {
        if (client instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}
