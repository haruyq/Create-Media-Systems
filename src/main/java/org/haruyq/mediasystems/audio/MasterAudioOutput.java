package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsThreads;

import org.haruyq.mediasystems.platform.MsMath;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import org.haruyq.mediasystems.playback.SoundChannels;
import org.lwjgl.openal.AL10;

import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

/**
 * Master stereo 48 kHz output sink for {@link SpatialAudioMixer}.
 *
 * <p>Default mode ({@link Backend#OPENAL_SINGLE}) allocates exactly <b>one</b> OpenAL stereo source
 * ({@code AL_SOURCE_RELATIVE = true}, zero 3D panning overhead) with 3 × 10 ms queued buffers (20–30 ms
 * total latency), completely bypassing Minecraft's per-speaker OpenAL channel limit while inheriting
 * Minecraft's audio device selection and master volume slider.</p>
 *
 * <p>Optional {@link Backend#DIRECT_LINE} mode writes 10 ms stereo blocks straight to a JavaSound
 * {@link SourceDataLine} for ~10 ms ultra-low-latency live keyboard/piano performance (0 OpenAL sources).</p>
 */
public final class MasterAudioOutput {
    public enum Backend {
        OPENAL_SINGLE,
        DIRECT_LINE
    }

    /** 10 ms per render block at 48 kHz. */
    public static final int BLOCK_FRAMES = AcousticDsp.SAMPLE_RATE / 100; // 480 frames
    private static final int BLOCK_BYTES = BLOCK_FRAMES * 4;              // 16-bit stereo LE
    private static final int AL_BUFFERS = 6;
    private static final int AL_QUEUE_TARGET = 5;                         // 50 ms jitter-free queue (zero underruns)
    private static final long PUMP_POLL_MS = 3;
    private static final long STALE_NANOS = 1_000_000_000L;

    private final SpatialAudioMixer mixer;
    private volatile Backend backend = Backend.OPENAL_SINGLE;
    private volatile boolean running;
    private volatile boolean alNeedsReinit;
    private volatile boolean alContextLost;

    // OpenAL single-source state (touched only on Minecraft's sound thread)
    private int alSource;
    private final int[] alBuffers = new int[AL_BUFFERS];
    private final ByteBuffer alPcm = ByteBuffer.allocateDirect(BLOCK_BYTES).order(ByteOrder.LITTLE_ENDIAN);
    private final float[] mixL = new float[BLOCK_FRAMES];
    private final float[] mixR = new float[BLOCK_FRAMES];
    private final AtomicLong postedAt = new AtomicLong();
    private final AtomicBoolean pumpStarted = new AtomicBoolean();
    private volatile Thread directThread;

    public MasterAudioOutput(SpatialAudioMixer mixer) {
        this.mixer = mixer;
    }

    public void configure(Backend targetBackend) {
        if (this.backend != targetBackend) {
            stop();
            this.backend = targetBackend;
        }
    }

    public Backend backend() {
        return backend;
    }

    /** Ensures the master output sink is active whenever at least one speaker/source needs playback. */
    public void ensureRunning() {
        if (running) return;
        running = true;
        if (backend == Backend.DIRECT_LINE) {
            startDirectLine();
        } else {
            alNeedsReinit = true;
            if (pumpStarted.compareAndSet(false, true)) {
                MsThreads.startDaemon("CMS Spatial Audio Pump", this::runOpenAlPump);
            }
        }
    }

    /** Called on {@code SoundEngineLoadEvent} (device switch / F3+T reload) to cleanly rebind the single AL source. */
    public void onSoundEngineReload() {
        if (backend == Backend.OPENAL_SINGLE) {
            // Old OpenAL context was destroyed; signal sound thread to drop stale IDs without alDelete* on new context.
            alContextLost = true;
            alNeedsReinit = true;
        }
    }

    public void stop() {
        running = false;
        if (backend == Backend.OPENAL_SINGLE) {
            try {
                SoundChannels.execute(this::destroyOpenAlOnSoundThread);
            } catch (RuntimeException ignored) {
                alSource = 0;
            }
        }
        Thread t = directThread;
        if (t != null) {
            t.interrupt();
        }
    }

    private void runOpenAlPump() {
        try {
            while (true) {
                Thread.sleep(running ? PUMP_POLL_MS : 25);
                if (!running || backend != Backend.OPENAL_SINGLE) continue;
                long posted = postedAt.get();
                if (posted == 0 || System.nanoTime() - posted >= STALE_NANOS) {
                    postedAt.set(System.nanoTime());
                    try {
                        SoundChannels.execute(() -> {
                            try {
                                pumpOpenAlOnSoundThread();
                            } finally {
                                postedAt.set(0);
                            }
                        });
                    } catch (RuntimeException ignored) {
                        postedAt.set(0);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void pumpOpenAlOnSoundThread() {
        if (!running || backend != Backend.OPENAL_SINGLE) {
            destroyOpenAlOnSoundThread();
            return;
        }
        if (alContextLost) {
            alContextLost = false;
            alSource = 0;
            for (int i = 0; i < AL_BUFFERS; i++) alBuffers[i] = 0;
        }
        if (alNeedsReinit || alSource == 0) {
            alNeedsReinit = false;
            initOpenAlOnSoundThread();
        }
        if (alSource == 0) return;

        float masterGain = masterVolume();
        AL10.alSourcef(alSource, AL10.AL_GAIN, masterGain);

        int processed = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_PROCESSED);
        while (processed-- > 0) {
            int buf = AL10.alSourceUnqueueBuffers(alSource);
            if (buf != 0) {
                fillAndQueue(buf);
            }
        }
        int queued = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_QUEUED);
        if (queued == 0) {
            for (int i = 0; i < AL_QUEUE_TARGET; i++) {
                fillAndQueue(alBuffers[i]);
            }
        }
        int state = AL10.alGetSourcei(alSource, AL10.AL_SOURCE_STATE);
        if (state != AL10.AL_PLAYING && AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_QUEUED) > 0) {
            AL10.alSourcePlay(alSource);
        }
    }

    private void initOpenAlOnSoundThread() {
        destroyOpenAlOnSoundThread();
        try {
            int src = AL10.alGenSources();
            if (src == 0) return;
            AL10.alSourcei(src, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
            AL10.alSource3f(src, AL10.AL_POSITION, 0f, 0f, 0f);
            AL10.alSource3f(src, AL10.AL_VELOCITY, 0f, 0f, 0f);
            AL10.alSourcef(src, AL10.AL_ROLLOFF_FACTOR, 0f);
            AL10.alSourcef(src, AL10.AL_GAIN, masterVolume());
            for (int i = 0; i < AL_BUFFERS; i++) {
                alBuffers[i] = AL10.alGenBuffers();
            }
            alSource = src;
            for (int i = 0; i < AL_QUEUE_TARGET; i++) {
                fillAndQueue(alBuffers[i]);
            }
            AL10.alSourcePlay(alSource);
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("CMS Spatial Audio failed to initialize OpenAL master source", e);
            destroyOpenAlOnSoundThread();
        }
    }

    private void destroyOpenAlOnSoundThread() {
        if (alSource != 0) {
            try {
                AL10.alSourceStop(alSource);
                int queued = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_QUEUED);
                while (queued-- > 0) {
                    AL10.alSourceUnqueueBuffers(alSource);
                }
                AL10.alDeleteSources(alSource);
            } catch (RuntimeException ignored) {
            }
            alSource = 0;
        }
        for (int i = 0; i < AL_BUFFERS; i++) {
            if (alBuffers[i] != 0) {
                try {
                    AL10.alDeleteBuffers(alBuffers[i]);
                } catch (RuntimeException ignored) {
                }
                alBuffers[i] = 0;
            }
        }
    }

    private void fillAndQueue(int bufferId) {
        mixer.renderBlock(mixL, mixR, BLOCK_FRAMES);
        alPcm.clear();
        for (int i = 0; i < BLOCK_FRAMES; i++) {
            alPcm.putShort(toShort(mixL[i]));
            alPcm.putShort(toShort(mixR[i]));
        }
        alPcm.flip();
        AL10.alBufferData(bufferId, AL10.AL_FORMAT_STEREO16, alPcm, AcousticDsp.SAMPLE_RATE);
        AL10.alSourceQueueBuffers(alSource, bufferId);
    }

    private synchronized void startDirectLine() {
        if (directThread != null && directThread.isAlive()) return;
        directThread = MsThreads.startDaemon("CMS Spatial Audio DirectLine", () -> {
            byte[] pcm = new byte[BLOCK_BYTES];
            float[] l = new float[BLOCK_FRAMES];
            float[] r = new float[BLOCK_FRAMES];
            AudioFormat format = new AudioFormat(AcousticDsp.SAMPLE_RATE, 16, 2, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format, BLOCK_BYTES * 3);
                line.start();
                while (running && backend == Backend.DIRECT_LINE) {
                    float master = masterVolume();
                    mixer.renderBlock(l, r, BLOCK_FRAMES);
                    for (int i = 0; i < BLOCK_FRAMES; i++) {
                        short sl = toShort(l[i] * master);
                        short sr = toShort(r[i] * master);
                        int off = i * 4;
                        pcm[off] = (byte) sl;
                        pcm[off + 1] = (byte) (sl >> 8);
                        pcm[off + 2] = (byte) sr;
                        pcm[off + 3] = (byte) (sr >> 8);
                    }
                    line.write(pcm, 0, pcm.length);
                }
                line.stop();
            } catch (LineUnavailableException | RuntimeException e) {
                LogUtils.getLogger().warn("CMS DirectLine audio output unavailable; falling back to OpenAL single-source", e);
                backend = Backend.OPENAL_SINGLE;
                alNeedsReinit = true;
                if (pumpStarted.compareAndSet(false, true)) {
                    MsThreads.startDaemon("CMS Spatial Audio Pump", this::runOpenAlPump);
                }
            } finally {
                directThread = null;
            }
        });
    }

    private static float masterVolume() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return 1.0f;
        return mc.options.getSoundSourceVolume(SoundSource.MASTER);
    }

    private static short toShort(float sample) {
        int s = Math.round(MsMath.clamp(sample, -1.0f, 1.0f) * 32767.0f);
        return (short) MsMath.clamp(s, Short.MIN_VALUE, Short.MAX_VALUE);
    }
}
