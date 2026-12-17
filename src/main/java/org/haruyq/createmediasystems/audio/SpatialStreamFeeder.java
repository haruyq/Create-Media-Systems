package org.haruyq.createmediasystems.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.haruyq.createmediasystems.playback.CmsStream;
import org.haruyq.createmediasystems.playback.StreamSound;
import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import net.minecraft.client.sounds.AudioStream;

/**
 * Pulls decoded 48 kHz PCM from active CMS {@link StreamSound}s into shared {@link AudioSourceNode}s
 * on a lightweight background daemon thread, completely bypassing Minecraft's per-stream OpenAL source limit.
 *
 * <p>Honors Tier 0 virtualization: non-video streams whose attached speakers are all out of range or
 * fully soundproofed automatically pause pulling until a listener approaches.</p>
 */
public final class SpatialStreamFeeder {
    /** Target FIFO queue depth (~60 ms at 48 kHz) balancing resilience against low video-sync latency. */
    private static final int TARGET_QUEUE_FRAMES = 2880;
    /** Chunk read size (~20 ms mono = 1920 bytes, stereo = 3840 bytes). */
    private static final int CHUNK_FRAMES = 960;
    /** Pipeline lead time reported to VlcAudio (FIFO ~50ms + OpenAL master queue ~30ms = 80ms). */
    private static final long VLC_LEAD_MICROS = 80_000L;

    public static final class Session {
        final StreamSound sound;
        final AudioSourceNode node;
        private final AtomicBoolean closed = new AtomicBoolean();
        @Nullable
        private volatile AudioStream opened;
        private volatile boolean ended;
        private byte[] transfer = new byte[CHUNK_FRAMES * 4];

        Session(StreamSound sound, AudioSourceNode node) {
            this.sound = sound;
            this.node = node;
            CompletableFuture<AudioStream> future = sound.openForSpatial();
            future.whenComplete((stream, error) -> {
                if (closed.get() || error != null || stream == null) {
                    if (stream != null) {
                        try { stream.close(); } catch (IOException ignored) {}
                    }
                    ended = true;
                    return;
                }
                if (stream instanceof CmsStream cms) {
                    cms.setSpatialLeadMicros(VLC_LEAD_MICROS);
                }
                this.opened = stream;
            });
        }

        public AudioSourceNode node() {
            return node;
        }

        public StreamSound sound() {
            return sound;
        }

        public boolean isActive() {
            return !closed.get() && !ended && !sound.isStopped();
        }

        void pump() {
            if (closed.get() || ended) return;
            if (sound.isStopped()) {
                close();
                return;
            }
            AudioStream stream = opened;
            if (stream == null) return;
            // Tier 0 virtualization: pause pulling non-video streams when all speakers are out of range / sealed.
            if (node.isVirtualized() && !node.hasVideo()) {
                return;
            }
            int queued = node.queuedFrames();
            if (queued >= TARGET_QUEUE_FRAMES) {
                return;
            }
            int channels = Math.max(1, stream.getFormat().getChannels());
            int wantBytes = CHUNK_FRAMES * channels * 2;
            try {
                ByteBuffer buf = stream.read(wantBytes);
                if (buf == null || !buf.hasRemaining()) {
                    // Check if stream finished naturally
                    if (sound.isUnderlyingDone()) {
                        ended = true;
                        close();
                    }
                    return;
                }
                buf.order(ByteOrder.LITTLE_ENDIAN);
                int bytes = buf.remaining();
                int frameBytes = channels * 2;
                int frames = bytes / frameBytes;
                if (frames <= 0) return;
                int copyBytes = frames * frameBytes;
                if (transfer.length < copyBytes) {
                    transfer = new byte[copyBytes];
                }
                buf.get(transfer, 0, copyBytes);
                if (channels == 1) {
                    node.pushMonoS16(transfer, 0, frames);
                } else {
                    node.pushStereoS16(transfer, 0, frames);
                }
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().debug("SpatialStreamFeeder closed stream after error: {}", e.getMessage());
                ended = true;
                close();
            }
        }

        public void close() {
            if (closed.compareAndSet(false, true)) {
                SESSIONS.remove(this);
                AudioStream s = opened;
                opened = null;
                if (s != null) {
                    try { s.close(); } catch (IOException ignored) {}
                }
                sound.stopAndRelease();
                node.close();
            }
        }
    }

    private static final Set<Session> SESSIONS = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    private SpatialStreamFeeder() {
    }

    public static Session start(StreamSound sound) {
        AudioSourceNode node = AudioSourceNode.pushStream(sound.hasVideo());
        Session session = new Session(sound, node);
        SESSIONS.add(session);
        ensureThread();
        return session;
    }

    public static void stopAll() {
        for (Session session : SESSIONS) {
            session.close();
        }
        SESSIONS.clear();
    }

    private static void ensureThread() {
        if (STARTED.compareAndSet(false, true)) {
            Thread.ofPlatform().daemon().name("CMS Spatial Stream Feeder").start(() -> {
                try {
                    while (true) {
                        if (SESSIONS.isEmpty()) {
                            Thread.sleep(20);
                            continue;
                        }
                        for (Session session : SESSIONS) {
                            session.pump();
                        }
                        Thread.sleep(5);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
    }
}
