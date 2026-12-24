package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.haruyq.mediasystems.api.audio.client.SpatialAudio.PcmProvider;
import org.haruyq.mediasystems.api.media.Speakers;
import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

/**
 * Shared 48 kHz stereo PCM audio source node feeding any number of virtual speakers simultaneously.
 *
 * <p>Decoding or synthesis runs strictly <b>once</b> per audio block into a 32,768-sample (682 ms)
 * circular history buffer. Every linked speaker reads its own speed-of-sound propagation delay offset
 * directly from this shared history buffer — achieving O(1) memory and L1-cache-friendly sharing even
 * when thousands of speakers play the same source.</p>
 */
public final class AudioSourceNode {
    /** 32,768 stereo frames (~682 ms at 48 kHz): holds > 350 ms propagation delay + block headroom. */
    static final int RING_SIZE = 1 << 15;
    static final int RING_MASK = RING_SIZE - 1;
    /** Maximum supported propagation delay offset in samples (~350 ms = ~120 blocks at 343 m/s). */
    public static final int MAX_DELAY_SAMPLES = 16_800;

    /** Pull-callback mode vs push-queue mode vs in-memory clip mode. */
    private enum Mode {
        PULL_CALLBACK,
        PUSH_STREAM,
        CLIP
    }

    private final Mode mode;
    @Nullable
    private final PcmProvider callback;
    @Nullable
    private final float[] clipData;
    private final int clipChannels;
    private final boolean clipLooping;
    private int clipCursor;

    // Shared rendered history ring (written once per block on audio thread; read by all attached voices)
    private final float[] histL = new float[RING_SIZE];
    private final float[] histR = new float[RING_SIZE];
    private int histWrite;
    private int blockStart;
    long lastPreparedBlock = Long.MIN_VALUE;
    private volatile long lastBlockEndFrame = Long.MIN_VALUE;

    // Lock-free SPSC incoming FIFO for push-based streams (VlcAudio / NativeAudio / PcmStream / LiveFeeds)
    private static final int FIFO_SIZE = 1 << 16; // 65,536 frames (~1.36 s)
    private static final int FIFO_MASK = FIFO_SIZE - 1;
    private final float[] fifoL;
    private final float[] fifoR;
    private final AtomicLong fifoWrite = new AtomicLong();
    private final AtomicLong fifoRead = new AtomicLong();

    // Scratch buffer for PULL_CALLBACK providers (audio thread only)
    private float[] pullScratch = new float[MasterAudioOutput.BLOCK_FRAMES * 2];

    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean virtualized = new AtomicBoolean();
    private final AtomicBoolean hasVideoFlag = new AtomicBoolean();
    private final AtomicInteger attachedSpeakers = new AtomicInteger();
    private volatile boolean callbackFailed;
    private volatile boolean finished;
    private volatile Runnable virtualizationListener;

    private AudioSourceNode(Mode mode, @Nullable PcmProvider callback, @Nullable float[] clipData,
                            int clipChannels, boolean clipLooping) {
        this.mode = mode;
        this.callback = callback;
        this.clipData = clipData;
        this.clipChannels = clipChannels;
        this.clipLooping = clipLooping;
        if (mode == Mode.PUSH_STREAM) {
            this.fifoL = new float[FIFO_SIZE];
            this.fifoR = new float[FIFO_SIZE];
        } else {
            this.fifoL = null;
            this.fifoR = null;
        }
    }

    /** Creates a push-based stream node (for VLC/NativeAudio/API/LiveFeeds decoders). */
    public static AudioSourceNode pushStream(boolean hasVideo) {
        AudioSourceNode node = new AudioSourceNode(Mode.PUSH_STREAM, null, null, 2, false);
        node.hasVideoFlag.set(hasVideo);
        return node;
    }

    /** Creates a real-time pull-callback node (for instruments and external mod PCM streams). */
    public static AudioSourceNode callback(PcmProvider provider) {
        return new AudioSourceNode(Mode.PULL_CALLBACK, provider, null, 2, false);
    }

    /** Creates an in-memory shared waveform clip node. */
    public static AudioSourceNode clip(float[] interleavedPcm, int channels, boolean looping) {
        return new AudioSourceNode(Mode.CLIP, null, interleavedPcm.clone(), MsMath.clamp(channels, 1, 2), looping);
    }

    public boolean hasVideo() {
        return hasVideoFlag.get();
    }

    public void setHasVideo(boolean hasVideo) {
        hasVideoFlag.set(hasVideo);
    }

    public boolean isClosed() {
        return closed.get();
    }

    public boolean isFinished() {
        return finished || closed.get();
    }

    /** Tier 0 virtualization state: true when all attached speakers are completely out of range / soundproofed. */
    public boolean isVirtualized() {
        return virtualized.get();
    }

    public void setVirtualized(boolean v) {
        if (virtualized.getAndSet(v) != v) {
            // Drop any stale buffered samples on both entering and exiting virtualization so resumed channels
            // never play outdated audio and re-lock immediately to the live master clock.
            flush();
            Runnable listener = virtualizationListener;
            if (listener != null) {
                listener.run();
            }
        }
    }

    public void onVirtualizationChanged(@Nullable Runnable listener) {
        this.virtualizationListener = listener;
    }

    int incrementSpeakers() {
        return attachedSpeakers.incrementAndGet();
    }

    int decrementSpeakers() {
        return attachedSpeakers.decrementAndGet();
    }

    public int speakerCount() {
        return attachedSpeakers.get();
    }

    /** Number of stereo frames currently queued in the push FIFO. */
    public int queuedFrames() {
        if (mode != Mode.PUSH_STREAM) return 0;
        return (int) Math.max(0, fifoWrite.get() - fifoRead.get());
    }

    /** Available writable capacity in the push FIFO. */
    public int writableFrames() {
        if (mode != Mode.PUSH_STREAM) return 0;
        return Math.max(0, FIFO_SIZE - 1 - queuedFrames());
    }

    /** Pushes 16-bit LE stereo interleaved PCM bytes into a PUSH_STREAM node (non-blocking, drops oldest if full). */
    public void pushStereoS16(byte[] pcm, int offset, int frames) {
        if (mode != Mode.PUSH_STREAM || closed.get() || frames <= 0) return;
        long w = fifoWrite.get();
        long r = fifoRead.get();
        long free = FIFO_SIZE - 1 - (w - r);
        if (frames > free) {
            // Advance reader slightly to keep stream live rather than building stale latency
            fifoRead.compareAndSet(r, w - (FIFO_SIZE - 1 - Math.min(frames, FIFO_SIZE - 2)));
        }
        int count = Math.min(frames, FIFO_SIZE - 2);
        for (int i = 0; i < count; i++) {
            int at = offset + i * 4;
            short sl = (short) ((pcm[at] & 0xFF) | (pcm[at + 1] << 8));
            short sr = (short) ((pcm[at + 2] & 0xFF) | (pcm[at + 3] << 8));
            int idx = (int) ((w + i) & FIFO_MASK);
            fifoL[idx] = sl * (1.0f / 32768.0f);
            fifoR[idx] = sr * (1.0f / 32768.0f);
        }
        fifoWrite.lazySet(w + count);
    }

    /** Pushes 16-bit LE mono PCM bytes into a PUSH_STREAM node (replicated to both L and R). */
    public void pushMonoS16(byte[] pcm, int offset, int frames) {
        if (mode != Mode.PUSH_STREAM || closed.get() || frames <= 0) return;
        long w = fifoWrite.get();
        long r = fifoRead.get();
        long free = FIFO_SIZE - 1 - (w - r);
        if (frames > free) {
            fifoRead.compareAndSet(r, w - (FIFO_SIZE - 1 - Math.min(frames, FIFO_SIZE - 2)));
        }
        int count = Math.min(frames, FIFO_SIZE - 2);
        for (int i = 0; i < count; i++) {
            int at = offset + i * 2;
            short s = (short) ((pcm[at] & 0xFF) | (pcm[at + 1] << 8));
            float f = s * (1.0f / 32768.0f);
            int idx = (int) ((w + i) & FIFO_MASK);
            fifoL[idx] = f;
            fifoR[idx] = f;
        }
        fifoWrite.lazySet(w + count);
    }

    /** Pushes float L/R arrays into a PUSH_STREAM node. */
    public void pushFloatStereo(float[] left, float[] right, int frames) {
        if (mode != Mode.PUSH_STREAM || closed.get() || frames <= 0) return;
        long w = fifoWrite.get();
        long r = fifoRead.get();
        long free = FIFO_SIZE - 1 - (w - r);
        if (frames > free) {
            fifoRead.compareAndSet(r, w - (FIFO_SIZE - 1 - Math.min(frames, FIFO_SIZE - 2)));
        }
        int count = Math.min(frames, FIFO_SIZE - 2);
        for (int i = 0; i < count; i++) {
            int idx = (int) ((w + i) & FIFO_MASK);
            fifoL[idx] = left[i];
            fifoR[idx] = right[i];
        }
        fifoWrite.lazySet(w + count);
    }

    /** Clears queued samples (e.g., on seek or flush). */
    public void flush() {
        if (mode == Mode.PUSH_STREAM) {
            fifoRead.set(fifoWrite.get());
        }
        Arrays.fill(histL, 0f);
        Arrays.fill(histR, 0f);
    }

    /**
     * Exact master mixer frame at which the next pushed sample will be consumed, using a lock-free
     * atomic snapshot of {@code (queuedFrames, lastBlockEndFrame)} to guarantee 0-sample L/R lock.
     */
    public long nextWriteMasterFrame(long fallbackMasterFrame) {
        int q;
        long end;
        int retries = 0;
        do {
            q = queuedFrames();
            end = lastBlockEndFrame;
        } while (q != queuedFrames() && ++retries < 4);
        long base = end != Long.MIN_VALUE ? Math.max(end, fallbackMasterFrame) : fallbackMasterFrame;
        return base + q;
    }

    /**
     * Advances this source once for the current audio block of {@code frames} samples, populating the
     * shared history ring. Called strictly on the audio render thread once per active source per block.
     */
    void prepareBlock(int frames, long blockEndFrame) {
        blockStart = histWrite;
        if (closed.get() || virtualized.get()) {
            // Write silence into history ring so any fading voice decays cleanly
            for (int i = 0; i < frames; i++) {
                int idx = (histWrite + i) & RING_MASK;
                histL[idx] = 0f;
                histR[idx] = 0f;
            }
            histWrite = (histWrite + frames) & RING_MASK;
            lastBlockEndFrame = blockEndFrame;
            return;
        }

        switch (mode) {
            case PULL_CALLBACK -> {
                int filled = 0;
                if (!callbackFailed && callback != null) {
                    if (pullScratch.length < frames * 2) {
                        pullScratch = new float[frames * 2];
                    }
                    try {
                        filled = MsMath.clamp(callback.read(pullScratch, frames), 0, frames);
                    } catch (RuntimeException e) {
                        callbackFailed = true;
                        LogUtils.getLogger().warn("SpatialAudio PcmProvider threw; muting source", e);
                    }
                }
                for (int i = 0; i < frames; i++) {
                    int idx = (histWrite + i) & RING_MASK;
                    if (i < filled) {
                        float l = pullScratch[i * 2];
                        float r = pullScratch[i * 2 + 1];
                        histL[idx] = Float.isFinite(l) ? l : 0f;
                        histR[idx] = Float.isFinite(r) ? r : 0f;
                    } else {
                        histL[idx] = 0f;
                        histR[idx] = 0f;
                    }
                }
            }
            case PUSH_STREAM -> {
                long r = fifoRead.get();
                long w = fifoWrite.get();
                int avail = (int) Math.min(frames, Math.max(0, w - r));
                for (int i = 0; i < avail; i++) {
                    int fIdx = (int) ((r + i) & FIFO_MASK);
                    int hIdx = (histWrite + i) & RING_MASK;
                    histL[hIdx] = fifoL[fIdx];
                    histR[hIdx] = fifoR[fIdx];
                }
                if (avail > 0) {
                    fifoRead.lazySet(r + avail);
                }
                for (int i = avail; i < frames; i++) {
                    int hIdx = (histWrite + i) & RING_MASK;
                    histL[hIdx] = 0f;
                    histR[hIdx] = 0f;
                }
            }
            case CLIP -> {
                int totalFrames = clipData == null ? 0 : clipData.length / clipChannels;
                for (int i = 0; i < frames; i++) {
                    int hIdx = (histWrite + i) & RING_MASK;
                    if (totalFrames == 0 || finished) {
                        histL[hIdx] = 0f;
                        histR[hIdx] = 0f;
                        continue;
                    }
                    if (clipCursor >= totalFrames) {
                        if (clipLooping) {
                            clipCursor = 0;
                        } else {
                            finished = true;
                            histL[hIdx] = 0f;
                            histR[hIdx] = 0f;
                            continue;
                        }
                    }
                    if (clipChannels == 1) {
                        float s = clipData[clipCursor++];
                        histL[hIdx] = s;
                        histR[hIdx] = s;
                    } else {
                        int off = clipCursor++ * 2;
                        histL[hIdx] = clipData[off];
                        histR[hIdx] = clipData[off + 1];
                    }
                }
            }
        }
        histWrite = (histWrite + frames) & RING_MASK;
        lastBlockEndFrame = blockEndFrame;
    }

    /**
     * Reads one mono sample for {@code channel} at frame offset {@code sampleOffset} inside the current block,
     * delayed by {@code delaySamples} (fractional linear interpolation for smooth Doppler / propagation delay).
     */
    float readDelayed(Speakers.Channel channel, int sampleOffset, float delaySamples) {
        float d = MsMath.clamp(delaySamples, 0f, MAX_DELAY_SAMPLES);
        int dInt = (int) d;
        float frac = d - dInt;
        int pos0 = (blockStart + sampleOffset - dInt) & RING_MASK;
        int pos1 = (pos0 - 1) & RING_MASK;
        return switch (channel) {
            case LEFT -> histL[pos0] + frac * (histL[pos1] - histL[pos0]);
            case RIGHT -> histR[pos0] + frac * (histR[pos1] - histR[pos0]);
            case MIX -> {
                float s0 = 0.5f * (histL[pos0] + histR[pos0]);
                float s1 = 0.5f * (histL[pos1] + histR[pos1]);
                yield s0 + frac * (s1 - s0);
            }
        };
    }

    public void close() {
        if (closed.compareAndSet(false, true) && callback != null) {
            try {
                callback.close();
            } catch (RuntimeException ignored) {
            }
        }
    }
}
