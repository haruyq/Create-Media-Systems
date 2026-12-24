package org.haruyq.mediasystems.client;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.haruyq.mediasystems.platform.MsMath;
import org.haruyq.mediasystems.platform.MsThreads;

/**
 * Threads of our own for the light's block scans and rays (stage lights, displays). Util.backgroundExecutor is the
 * game's pool for chunk loading and lighting: long jobs there hold those up.
 */
public final class Workers {
    public static final Executor LIGHT = new ThreadPoolExecutor(threads(), threads(), 0, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(), MsThreads.daemonFactory("CMS light", 0, Thread.NORM_PRIORITY - 1));

    private Workers() {
    }

    private static int threads() {
        return MsMath.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 3);
    }
}
