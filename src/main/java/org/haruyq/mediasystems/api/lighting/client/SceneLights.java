package org.haruyq.mediasystems.api.lighting.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Objects;

import org.haruyq.mediasystems.lighting.scene.SceneLightEngine;
import org.jetbrains.annotations.ApiStatus;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * High-performance client-side architectural and scene lighting API for external mods.
 *
 * <p>Unlike per-frame block-entity renderers, lights are registered once as retained {@link Handle}s with a
 * {@link Mobility} hint:
 * <ul>
 *   <li>{@link Mobility#STATIC} and {@link Mobility#STATIONARY} lights are merged into a chunk-shared GPU Surface Cache
 *       Lightmap Atlas (sub-block soft shadows + 1-bounce colored GI) so dozens or hundreds of architectural lights
 *       render in a single pass per chunk section with zero per-frame raytracing.</li>
 *   <li>{@link Mobility#DYNAMIC} lights move or animate freely each frame in a clustered GPU pass.</li>
 * </ul>
 * Call from the client render/tick thread. Handles are automatically released when the client leaves the level.
 */
@ApiStatus.Experimental
public final class SceneLights {
    private SceneLights() {
    }

    /** How often a light's position, shape, or color changes, guiding caching and atlas baking. */
    public enum Mobility {
        /** Position, geometry, and color never change: baked into the chunk Lightmap Atlas once. */
        STATIC,
        /** Position and geometry are fixed; color, brightness, or enabled state may toggle or dim. */
        STATIONARY,
        /** Position or direction changes every frame: evaluated in the real-time clustered dynamic pass. */
        DYNAMIC
    }

    /** Emitter geometry. */
    public enum Kind {
        /** Rectangular area light (ceiling panel, fluorescent fixture, window, backlit wall) with exact polygonal form factor. */
        AREA_RECT,
        /** Conical spotlight / recessed downlight / uplight / floodlight. */
        SPOT,
        /** Omnidirectional point light (bulb, lantern, chandelier, sconce). */
        POINT,
        /** Linear strip / cove light emitting along a line segment. */
        STRIP
    }

    /**
     * Immutable description of a scene light in world block coordinates.
     *
     * @param kind          emitter shape
     * @param mobility      caching policy
     * @param origin        world position (corner of AREA_RECT, start of STRIP, apex of SPOT, center of POINT)
     * @param direction     unit outward normal (AREA_RECT / STRIP) or cone axis (SPOT); ignored for POINT
     * @param right         unit right axis (AREA_RECT) or segment end-start direction (STRIP)
     * @param up            unit up axis (AREA_RECT)
     * @param paramA        width (AREA_RECT / STRIP), tan(halfAngle) (SPOT), or bulb radius (POINT)
     * @param paramB        height (AREA_RECT), segment length (STRIP), or edge softness 0..1 (SPOT)
     * @param range         maximum influence radius in blocks (clamped to 1..64)
     * @param color         RGB hex (0xRRGGBB)
     * @param strength      intensity multiplier (0..4, typical architectural light 0.5..1.5)
     * @param bounceGi      whether to include 1-bounce colored global illumination
     * @param specular      whether glossy blocks and water reflect this light
     * @param enabled       whether the light is currently on
     */
    public record Spec(
            Kind kind,
            Mobility mobility,
            Vec3 origin,
            Vec3 direction,
            Vec3 right,
            Vec3 up,
            float paramA,
            float paramB,
            float range,
            int color,
            float strength,
            boolean bounceGi,
            boolean specular,
            boolean enabled
    ) {
        public Spec {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(mobility, "mobility");
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(up, "up");
            range = MsMath.clamp(range, 1f, 64f);
            color &= 0xFFFFFF;
            strength = MsMath.clamp(strength, 0f, 8f);
        }

        /** Rectangular architectural area light anchored at lower-left {@code origin} with orthonormal basis {@code right, up, out}. */
        public static Spec areaRect(Vec3 origin, Vec3 right, Vec3 up, Vec3 out, float width, float height,
                                    int color, float strength, float range, Mobility mobility,
                                    boolean bounceGi, boolean specular) {
            return new Spec(Kind.AREA_RECT, mobility, origin, out.normalize(), right.normalize(), up.normalize(),
                    Math.max(0.1f, width), Math.max(0.1f, height), range, color, strength, bounceGi, specular, true);
        }

        /** Conical spotlight / recessed downlight pointing along {@code direction}. */
        public static Spec spot(Vec3 origin, Vec3 direction, float halfAngleDegrees, float softness, float range,
                                int color, float strength, Mobility mobility, boolean bounceGi, boolean specular) {
            float halfRad = (float) Math.toRadians(MsMath.clamp(halfAngleDegrees, 2f, 80f));
            float tan = (float) Math.tan(halfRad);
            return new Spec(Kind.SPOT, mobility, origin, direction.normalize(), Vec3.ZERO, Vec3.ZERO,
                    tan, MsMath.clamp(softness, 0.05f, 1f), range, color, strength, bounceGi, specular, true);
        }

        /** Omnidirectional point light (lamp, lantern, sconce, chandelier). */
        public static Spec point(Vec3 position, float range, int color, float strength, Mobility mobility,
                                 boolean bounceGi, boolean specular) {
            return new Spec(Kind.POINT, mobility, position, new Vec3(0, -1, 0), Vec3.ZERO, Vec3.ZERO,
                    0.18f, 0f, range, color, strength, bounceGi, specular, true);
        }

        /** Linear LED strip / indirect cove light from {@code start} to {@code end} shining generally toward {@code normal}. */
        public static Spec strip(Vec3 start, Vec3 end, Vec3 normal, float width, float range, int color,
                                 float strength, Mobility mobility, boolean bounceGi, boolean specular) {
            Vec3 seg = end.subtract(start);
            float len = (float) Math.max(0.1, seg.length());
            Vec3 axis = seg.lengthSqr() > 1e-6 ? seg.normalize() : new Vec3(1, 0, 0);
            Vec3 n = normal.lengthSqr() > 1e-6 ? normal.normalize() : new Vec3(0, -1, 0);
            return new Spec(Kind.STRIP, mobility, start, n, axis, Vec3.ZERO,
                    Math.max(0.05f, width), len, range, color, strength, bounceGi, specular, true);
        }

        public Spec withColorAndStrength(int newColor, float newStrength) {
            return new Spec(kind, mobility, origin, direction, right, up, paramA, paramB, range,
                    newColor, newStrength, bounceGi, specular, enabled);
        }

        public Spec withEnabled(boolean newEnabled) {
            return new Spec(kind, mobility, origin, direction, right, up, paramA, paramB, range,
                    color, strength, bounceGi, specular, newEnabled);
        }
    }

    /** A registered light in the client world; keep it while the light exists and {@link #remove()} when gone. */
    @ApiStatus.NonExtendable
    public interface Handle extends AutoCloseable {
        /** Replaces this light's full specification. */
        void update(Spec spec);

        /** Fast update for dimming or color-shifting a {@link Mobility#STATIONARY} or {@link Mobility#DYNAMIC} light. */
        void setColorAndStrength(int color, float strength);

        /** Turns this light on or off without discarding its registration. */
        void setEnabled(boolean enabled);

        /** Current specification. */
        Spec spec();

        /** Removes this light from the scene and frees its cached contribution. */
        void remove();

        @Override
        default void close() {
            remove();
        }
    }

    /** Registers a new scene light in {@code level} on the client and returns its handle. */
    public static Handle add(Level level, Spec spec) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(spec, "spec");
        return SceneLightEngine.add(level, spec);
    }

    /** Number of active lights currently registered in the client scene. */
    public static int activeCount() {
        return SceneLightEngine.activeCount();
    }
}
