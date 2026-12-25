package org.haruyq.mediasystems.api.audio.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Objects;

import org.haruyq.mediasystems.audio.AcousticZoneRegistry;
import org.jetbrains.annotations.ApiStatus;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Room acoustics sampling and explicit architectural zone overrides for CMS's spatial acoustics engine.
 * External mods can query the live estimated room acoustics at any position or blend custom hall/studio
 * profiles inside specific bounding volumes.
 */
@ApiStatus.Experimental
public final class AcousticZones {
    private AcousticZones() {
    }

    /**
     * Broadband and 3-band room acoustic response parameters.
     *
     * @param rt60Low       low-frequency reverberation time (~250 Hz) in seconds (0.05..10)
     * @param rt60Mid       mid-frequency reverberation time (~1 kHz) in seconds (0.05..10)
     * @param rt60High      high-frequency reverberation time (~4 kHz) in seconds (0.05..10)
     * @param preDelayMs    initial early-reflection onset delay in milliseconds (0..180)
     * @param earlyLevel    early reflection wet level (0..2)
     * @param lateLevel     late diffuse tail wet level (0..2)
     * @param openSkyRatio  fraction of acoustic energy escaping to open sky (0 = enclosed, 1 = open field)
     * @param meanFreePath  average distance between wall bounces in blocks (1..128)
     */
    public record RoomProfile(
            float rt60Low,
            float rt60Mid,
            float rt60High,
            float preDelayMs,
            float earlyLevel,
            float lateLevel,
            float openSkyRatio,
            float meanFreePath
    ) {
        public RoomProfile {
            rt60Low = MsMath.clamp(rt60Low, 0.05f, 10.0f);
            rt60Mid = MsMath.clamp(rt60Mid, 0.05f, 10.0f);
            rt60High = MsMath.clamp(rt60High, 0.05f, 10.0f);
            preDelayMs = MsMath.clamp(preDelayMs, 0f, 180f);
            earlyLevel = MsMath.clamp(earlyLevel, 0f, 2.0f);
            lateLevel = MsMath.clamp(lateLevel, 0f, 2.0f);
            openSkyRatio = MsMath.clamp(openSkyRatio, 0f, 1f);
            meanFreePath = MsMath.clamp(meanFreePath, 1f, 128f);
        }

        public static final RoomProfile STUDIO = new RoomProfile(0.32f, 0.26f, 0.20f, 4f, 0.35f, 0.18f, 0.0f, 4.0f);
        public static final RoomProfile LIVE_HOUSE = new RoomProfile(1.15f, 0.95f, 0.72f, 16f, 0.65f, 0.52f, 0.02f, 10.0f);
        public static final RoomProfile CONCERT_HALL = new RoomProfile(2.35f, 2.10f, 1.55f, 32f, 0.80f, 0.82f, 0.0f, 22.0f);
        public static final RoomProfile CATHEDRAL = new RoomProfile(5.20f, 4.60f, 3.10f, 55f, 0.85f, 1.05f, 0.0f, 40.0f);
        public static final RoomProfile OUTDOOR = new RoomProfile(0.25f, 0.20f, 0.15f, 45f, 0.22f, 0.06f, 0.92f, 52.0f);

        /** Linearly blends {@code this} toward {@code other} by {@code t} in [0, 1]. */
        public RoomProfile lerp(RoomProfile other, float t) {
            float k = MsMath.clamp(t, 0f, 1f);
            float inv = 1f - k;
            return new RoomProfile(
                    rt60Low * inv + other.rt60Low * k,
                    rt60Mid * inv + other.rt60Mid * k,
                    rt60High * inv + other.rt60High * k,
                    preDelayMs * inv + other.preDelayMs * k,
                    earlyLevel * inv + other.earlyLevel * k,
                    lateLevel * inv + other.lateLevel * k,
                    openSkyRatio * inv + other.openSkyRatio * k,
                    meanFreePath * inv + other.meanFreePath * k
            );
        }
    }

    /** Retained handle for a registered acoustic zone override; automatically cleared when leaving the level. */
    public interface Handle extends AutoCloseable {
        void update(AABB bounds, RoomProfile profile, float blendWeight);

        boolean isActive();

        @Override
        void close();
    }

    /**
     * Registers an acoustic zone override inside {@code bounds}. {@code blendWeight} controls how strongly
     * {@code profile} blends over the automatic 3D probe (0 = none, 1 = full override).
     */
    public static Handle addOverride(Level level, AABB bounds, RoomProfile profile, float blendWeight) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(profile, "profile");
        return AcousticZoneRegistry.addOverride(level, bounds, profile, MsMath.clamp(blendWeight, 0f, 1f));
    }

    /** Returns the latest active room acoustic profile at {@code position} (including any zone overrides). */
    public static RoomProfile sample(Level level, Vec3 position) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(position, "position");
        return AcousticZoneRegistry.sample(level, position);
    }
}
