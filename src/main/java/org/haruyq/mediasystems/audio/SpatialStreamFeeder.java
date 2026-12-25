package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsThreads;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.haruyq.mediasystems.playback.CmsStream;
import org.haruyq.mediasystems.playback.StreamSound;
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
    /** Target FIFO queue depth (~90 ms at 48 kHz) resilient against Windows 15.6 ms timer sleep jitter. */
    private static final int TARGET_QUEUE_FRAMES = 4320;
    /** Chunk read size (~20 ms mono = 1920 bytes, stereo = 3840 bytes). */
    private static final int CHUNK_FRAMES = 960;
    /** Master output sink queue latency (5x10ms OpenAL buffers = 50 ms; DirectLine = 15 ms). */
    private static final long OPENAL_LATENCY_MICROS = 50_000L;
    private static final long DIRECT_LINE_LATENCY_MICROS = 15_000L;
    /** Maximum chunks pumped per wake cycle so newly resumed streams fill smoothly on the first wakeup. */
    private static final int MAX_CHUNKS_PER_PUMP = 5;

    public static final class Session {
        final StreamSound sound;
        final AudioSourceNode node;
        private final AtomicBoolean closed = new AtomicBoolean();
        @Nullable
        private volatile AudioStream opened;
        private volatile boolean ended;
        private boolean wasVirtualized;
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
                    long outLat = outputLatencyMicros();
                    cms.setSpatialLeadMicros(outLat + TARGET_QUEUE_FRAMES * 1_000_000L / AcousticDsp.SAMPLE_RATE);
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
            // Tier 0 virtualization: pause pulling non-video streams when all speakers are out of range / sealed,
            // discarding stale buffered chunks so resuming snaps back in 0-sample sync with sibling channels.
            if (node.isVirtualized() && !node.hasVideo()) {
                if (!wasVirtualized) {
                    wasVirtualized = true;
                    node.flush();
                    if (stream instanceof CmsStream cms) {
                        cms.onSpatialVirtualized();
                    }
                }
                return;
            }
            if (wasVirtualized) {
                wasVirtualized = false;
                node.flush();
            }
            int channels = Math.max(1, stream.getFormat().getChannels());
            int wantBytes = CHUNK_FRAMES * channels * 2;
            long outLatency = outputLatencyMicros();
            SpatialAudioMixer mixer = SpatialAudioClient.mixer();

            for (int c = 0; c < MAX_CHUNKS_PER_PUMP; c++) {
                int queued = node.queuedFrames();
                if (queued >= TARGET_QUEUE_FRAMES) {
                    return;
                }
                long playFrame = node.nextWriteMasterFrame(mixer.masterRenderedFrames());
                long masterFrame = Math.max(0L, playFrame - queued);
                if (stream instanceof CmsStream cms) {
                    cms.setSpatialClock(masterFrame, queued, outLatency);
                }
                try {
                    ByteBuffer buf = stream.read(wantBytes);
                    if (buf == null || !buf.hasRemaining()) {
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
                    return;
                }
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
        SpatialAudioClient.output().ensureRunning();
        Session session = new Session(sound, node);
        SESSIONS.add(session);
        ensureThread();
        return session;
    }

    private static long outputLatencyMicros() {
        return SpatialAudioClient.output().backend() == MasterAudioOutput.Backend.DIRECT_LINE
                ? DIRECT_LINE_LATENCY_MICROS
                : OPENAL_LATENCY_MICROS;
    }

    public static void stopAll() {
        for (Session session : SESSIONS) {
            session.close();
        }
        SESSIONS.clear();
    }

    private static void ensureThread() {
        if (STARTED.compareAndSet(false, true)) {
            MsThreads.startDaemon("CMS Spatial Stream Feeder", () -> {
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
