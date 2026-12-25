package org.haruyq.mediasystems.playback;

import org.haruyq.mediasystems.platform.MsThreads;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.mojang.blaze3d.audio.Channel;

/**
 * Refills the OpenAL buffers of CMS's streams on the sound thread every {@link #PERIOD_MILLIS}. Vanilla refills
 * them once per client tick, and ticks run in the render loop, so at low FPS a frame longer than what a stream keeps
 * queued (about 0.4 s of a native player's, see VlcAudio) ran its source dry: the sound crackled as the engine dropped
 * and restarted it.
 */
public final class StreamPump {
    private static final long PERIOD_MILLIS = 20;
    /** How often instead while a live stream plays (see {@link #live}): it keeps only a few milliseconds queued. */
    private static final long LIVE_PERIOD_MILLIS = 2;
    /** How long a queued pass may wait before another is queued anyway: the engine drops its queue as it reloads. */
    private static final long STALE_NANOS = 1_000_000_000L;
    private static final Set<Channel> CHANNELS = ConcurrentHashMap.newKeySet();
    private static final Set<Channel> FAST = ConcurrentHashMap.newKeySet();
    private static final Set<Runnable> LIVE = ConcurrentHashMap.newKeySet();
    /** When the pass waiting on the sound thread was queued (System.nanoTime); 0 for none. */
    private static final AtomicLong POSTED_AT = new AtomicLong();

    static {
        MsThreads.startDaemon("CMS stream pump", StreamPump::run);
    }

    private StreamPump() {
    }

    /** {@code channel} plays a {@link CmsStream}; until it is destroyed. */
    public static void add(Channel channel, boolean fast) {
        CHANNELS.add(channel);
        if (fast) FAST.add(channel);
        else FAST.remove(channel);
    }

    public static void remove(Channel channel) {
        CHANNELS.remove(channel);
        FAST.remove(channel);
    }

    /**
     * A stream played as it is made (an instrument) is open: until it {@link #ended}, the channels are refilled every
     * {@link #LIVE_PERIOD_MILLIS}, and {@code afterRefill} runs after each refill, on the sound thread.
     */
    public static void live(Runnable afterRefill) {
        LIVE.add(afterRefill);
    }

    public static void ended(Runnable afterRefill) {
        LIVE.remove(afterRefill);
    }

    private static void run() {
        try {
            while (true) {
                Thread.sleep(LIVE.isEmpty() && FAST.isEmpty() ? PERIOD_MILLIS : LIVE_PERIOD_MILLIS);
                long posted = POSTED_AT.get();
                // One pass queued at a time: a pass that takes longer than the period, queued every period anyway,
                // piled up on the sound thread without end, and every sound the game played (each waits on that
                // thread) froze it a while longer. Past STALE_NANOS it is taken as dropped (the engine reloading).
                if (!CHANNELS.isEmpty() && (posted == 0 || System.nanoTime() - posted >= STALE_NANOS)) {
                    POSTED_AT.set(System.nanoTime());
                    // updateStream only tops up what OpenAL has played, so an extra call costs nothing.
                    SoundChannels.execute(() -> {
                        try {
                            CHANNELS.forEach(Channel::updateStream);
                            LIVE.forEach(Runnable::run);
                        } finally {
                            POSTED_AT.set(0);
                        }
                    });
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
