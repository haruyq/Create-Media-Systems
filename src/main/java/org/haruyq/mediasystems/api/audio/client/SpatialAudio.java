package org.haruyq.mediasystems.api.audio.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Objects;

import org.haruyq.mediasystems.api.media.Speakers;
import org.haruyq.mediasystems.audio.SpatialAudioClient;
import org.jetbrains.annotations.ApiStatus;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * High-performance client-side spatial audio and virtual speaker API for external mods.
 *
 * <p>Unlike Minecraft's OpenAL per-source pool (capped at 255 total / 8 vanilla streaming channels),
 * CMS renders all registered speakers through a dedicated 48 kHz spatial mixer feeding a single
 * master stereo output, supporting unlimited virtual speakers with automatic multi-tier culling,
 * spatial clustering, 3-band occlusion/diffraction, speed-of-sound propagation delay, directional
 * early reflections, and 16-channel modulated FDN room reverberation.</p>
 *
 * <p>Handles are retained until {@link Handle#close()} is called or the client leaves the level.</p>
 */
@ApiStatus.Experimental
public final class SpatialAudio {
    /** Native mixer sample rate in Hz. */
    public static final int SAMPLE_RATE = 48_000;

    private SpatialAudio() {
    }

    /** Real-time non-blocking 48 kHz stereo PCM audio callback supplied by an external mod. */
    @ApiStatus.OverrideOnly
    @FunctionalInterface
    public interface PcmProvider {
        /**
         * Writes up to {@code frames} stereo frames (interleaved L, R in {@code [-1, 1]}) into
         * {@code stereoInterleaved}. Returns the number of frames written; remaining frames are treated
         * as silence. Called on the audio render thread every ~10 ms: must never block.
         */
        int read(float[] stereoInterleaved, int frames);

        /** Called when the last speaker referencing this source closes. */
        default void close() {
        }
    }

    /** Audio content bound to one or more virtual speakers. */
    public sealed interface Source permits MediaBlockSource, PcmCallbackSource, ClipSource {
    }

    /** Binds to an existing CMS media source block (DiscReader, Display, LineMixer, Jukebox, etc.). */
    public record MediaBlockSource(BlockPos sourceBlock) implements Source {
        public MediaBlockSource {
            Objects.requireNonNull(sourceBlock, "sourceBlock");
            sourceBlock = sourceBlock.immutable();
        }
    }

    /** Binds to a custom real-time 48 kHz PCM generator supplied by an external mod. */
    public record PcmCallbackSource(PcmProvider provider) implements Source {
        public PcmCallbackSource {
            Objects.requireNonNull(provider, "provider");
        }
    }

    /** Binds to a shared in-memory 48 kHz waveform clip (mono or interleaved stereo). */
    public record ClipSource(float[] interleavedPcm, int channels, boolean looping) implements Source {
        public ClipSource {
            Objects.requireNonNull(interleavedPcm, "interleavedPcm");
            channels = MsMath.clamp(channels, 1, 2);
            interleavedPcm = interleavedPcm.clone();
        }
    }

    /**
     * Radiation pattern of a virtual speaker: full clarity inside {@code innerConeDegrees},
     * tapering to {@code outerGain} and {@code outerHighCutHz} past {@code outerConeDegrees}.
     */
    public record Directivity(
            float innerConeDegrees,
            float outerConeDegrees,
            float outerGain,
            float outerHighCutHz
    ) {
        public Directivity {
            innerConeDegrees = MsMath.clamp(innerConeDegrees, 5f, 360f);
            outerConeDegrees = MsMath.clamp(outerConeDegrees, innerConeDegrees, 360f);
            outerGain = MsMath.clamp(outerGain, 0.02f, 1.0f);
            outerHighCutHz = MsMath.clamp(outerHighCutHz, 250f, 20_000f);
        }

        public static final Directivity OMNI = new Directivity(360f, 360f, 1.0f, 20_000f);
        public static final Directivity PA_SPEAKER = new Directivity(130f, 245f, 0.32f, 3600f);
        public static final Directivity LINE_ARRAY = new Directivity(140f, 235f, 0.28f, 3200f);
        public static final Directivity BROADCAST_HORN = new Directivity(90f, 200f, 0.25f, 2200f);
    }

    /** Immutable configuration of a virtual speaker in world coordinates. */
    public record SpeakerSpec(
            Source source,
            Vec3 position,
            Vec3 direction,
            Directivity directivity,
            Speakers.Channel channel,
            SoundSource category,
            float volume,
            float maxRange,
            boolean spatialAcoustics,
            boolean propagationDelay,
            boolean enabled
    ) {
        public SpeakerSpec {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(directivity, "directivity");
            Objects.requireNonNull(channel, "channel");
            Objects.requireNonNull(category, "category");
            direction = direction.lengthSqr() > 1e-6 ? direction.normalize() : new Vec3(0, 0, 1);
            volume = MsMath.clamp(volume, 0f, 2.0f);
            maxRange = MsMath.clamp(maxRange, 1f, 256f);
        }

        /** Omnidirectional virtual speaker at {@code position}. */
        public static SpeakerSpec omni(Source source, Vec3 position, float volume, float maxRange) {
            return new SpeakerSpec(source, position, new Vec3(0, 0, 1), Directivity.OMNI,
                    Speakers.Channel.MIX, SoundSource.RECORDS, volume, maxRange, true, true, true);
        }

        /** Directional PA speaker at {@code position} facing {@code direction}. */
        public static SpeakerSpec paSpeaker(Source source, Vec3 position, Vec3 direction,
                                            Speakers.Channel channel, float volume, float maxRange) {
            return new SpeakerSpec(source, position, direction, Directivity.PA_SPEAKER,
                    channel, SoundSource.RECORDS, volume, maxRange, true, true, true);
        }

        public SpeakerSpec withPosition(Vec3 newPosition, Vec3 newDirection) {
            return new SpeakerSpec(source, newPosition, newDirection, directivity, channel, category,
                    volume, maxRange, spatialAcoustics, propagationDelay, enabled);
        }

        public SpeakerSpec withVolume(float newVolume) {
            return new SpeakerSpec(source, position, direction, directivity, channel, category,
                    newVolume, maxRange, spatialAcoustics, propagationDelay, enabled);
        }

        public SpeakerSpec withEnabled(boolean newEnabled) {
            return new SpeakerSpec(source, position, direction, directivity, channel, category,
                    volume, maxRange, spatialAcoustics, propagationDelay, newEnabled);
        }
    }

    /** Retained handle to a registered virtual speaker; automatically released on level unload. */
    public interface Handle extends AutoCloseable {
        void update(SpeakerSpec spec);

        void setPosition(Vec3 position, Vec3 direction);

        void setVolume(float volume);

        void setEnabled(boolean enabled);

        boolean isActive();

        @Override
        void close();
    }

    /** Live diagnostic snapshot of the CMS spatial audio engine. */
    public record Stats(
            int registeredSpeakers,
            int activeVoices,
            int clusteredVoices,
            int culledSpeakers,
            int activeSources,
            int virtualizedSources,
            float lastBlockMicros,
            float rt60Mid,
            float openSkyRatio
    ) {
        public static final Stats EMPTY = new Stats(0, 0, 0, 0, 0, 0, 0f, 0f, 1f);
    }

    /** Registers a new virtual speaker (no per-speaker OpenAL channel limit). */
    public static Handle addSpeaker(Level level, SpeakerSpec spec) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(spec, "spec");
        return SpatialAudioClient.addApiSpeaker(level, spec);
    }

    /** Creates a {@link Source} bound to any existing CMS media block (DiscReader, Display, LineMixer, etc.). */
    public static Source fromMediaBlock(BlockPos sourceBlock) {
        return new MediaBlockSource(sourceBlock);
    }

    /** Creates a {@link Source} driven by an external mod's real-time 48 kHz PCM callback. */
    public static Source fromPcmStream(PcmProvider provider) {
        return new PcmCallbackSource(provider);
    }

    /** Creates a {@link Source} from an in-memory 48 kHz waveform clip (shared across all attached speakers). */
    public static Source fromClip(float[] interleavedPcm, int channels, boolean looping) {
        return new ClipSource(interleavedPcm, channels, looping);
    }

    /** Whether CMS's built-in spatial acoustics engine is currently enabled. */
    public static boolean isEnabled() {
        return SpatialAudioClient.isActive();
    }

    /** Returns live mixer and acoustic probe telemetry. */
    public static Stats stats() {
        return SpatialAudioClient.stats();
    }
}
