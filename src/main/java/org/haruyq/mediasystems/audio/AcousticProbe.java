package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.mediasystems.api.audio.client.AcousticMaterials.Material;
import org.haruyq.mediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.mediasystems.blocks.soundproof.AcousticPanelBlock;
import org.haruyq.mediasystems.blocks.soundproof.Soundproofing;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * Physics-based 3D voxel acoustic probe: estimates room volume (via wall-to-wall Mean Free Path),
 * open-sky escape ratio, 3-band Eyring reverberation time (RT60), 16 directional Early Reflection taps,
 * and 3-band direct occlusion + doorway portal diffraction.
 *
 * <p>Operates against the lightweight {@link VoxelWorld} abstraction so both live Minecraft {@link Level}s
 * and deterministic headless JUnit room models (small studio, concert hall, stone cathedral, outdoor stage,
 * soundproof booth) run the exact same raytracing math.</p>
 */
public final class AcousticProbe {
    public static final float SPEED_OF_SOUND = 343.0f;
    public static final int RAY_COUNT = 64;
    public static final int MAX_BOUNCES = 4;
    public static final float MAX_RAY_DIST = 112.0f;
    public static final int MAX_EARLY_TAPS = 16;

    /** Natural air energy attenuation (Nepers/m) for Low (250 Hz), Mid (1 kHz), High (4 kHz). */
    private static final float AIR_ATTEN_LOW = 0.00035f;
    private static final float AIR_ATTEN_MID = 0.0014f;
    private static final float AIR_ATTEN_HIGH = 0.0055f;
    /** Baseline micro-roughness/crevice/furnishing absorption so empty stone boxes don't ring infinitely. */
    private static final float BASE_DIFFUSE_ABSORB = 0.065f;

    /** Precomputed 64 Fibonacci-sphere ray directions (uniform 3D solid-angle coverage). */
    private static final float[] RAY_DX = new float[RAY_COUNT];
    private static final float[] RAY_DY = new float[RAY_COUNT];
    private static final float[] RAY_DZ = new float[RAY_COUNT];

    /** 16 directional Early Reflection bins (8 horizontal octants + 4 upper diagonals + 4 lower diagonals). */
    private static final float[] BIN_X = new float[MAX_EARLY_TAPS];
    private static final float[] BIN_Y = new float[MAX_EARLY_TAPS];
    private static final float[] BIN_Z = new float[MAX_EARLY_TAPS];

    static {
        double goldenAngle = Math.PI * (3.0 - Math.sqrt(5.0));
        for (int i = 0; i < RAY_COUNT; i++) {
            double y = 1.0 - (2.0 * (i + 0.5)) / RAY_COUNT;
            double r = Math.sqrt(Math.max(0.0, 1.0 - y * y));
            double theta = goldenAngle * i;
            RAY_DX[i] = (float) (Math.cos(theta) * r);
            RAY_DY[i] = (float) y;
            RAY_DZ[i] = (float) (Math.sin(theta) * r);
        }
        // 8 horizontal bins (every 45 deg), 4 upper hemisphere, 4 lower hemisphere
        for (int i = 0; i < 8; i++) {
            double a = i * (Math.PI / 4.0);
            BIN_X[i] = (float) Math.cos(a);
            BIN_Y[i] = 0f;
            BIN_Z[i] = (float) Math.sin(a);
        }
        float invSqrt2 = (float) (1.0 / Math.sqrt(2.0));
        for (int i = 0; i < 4; i++) {
            double a = (i + 0.5) * (Math.PI / 2.0);
            float cx = (float) Math.cos(a) * invSqrt2;
            float cz = (float) Math.sin(a) * invSqrt2;
            BIN_X[8 + i] = cx;
            BIN_Y[8 + i] = invSqrt2;
            BIN_Z[8 + i] = cz;
            BIN_X[12 + i] = cx;
            BIN_Y[12 + i] = -invSqrt2;
            BIN_Z[12 + i] = cz;
        }
    }

    /** Abstract voxel query interface for deterministic headless testing and thread-safe Level access. */
    public interface VoxelWorld {
        boolean isInBounds(int x, int y, int z);

        boolean isOpaque(int x, int y, int z);

        boolean isSoundproofSheeted(int x, int y, int z);

        Material materialAt(int x, int y, int z);

        /** Optional partial-shape pass-through (e.g. open door, fence) returning 0..1 solid coverage. */
        default float solidCoverage(int x, int y, int z) {
            return isOpaque(x, y, z) ? 1.0f : 0.0f;
        }

        /** Whether the chunk containing {@code (x, z)} is currently loaded and readable. */
        default boolean isChunkLoaded(int x, int z) {
            return true;
        }

        /** Whether {@code (x, y, z)} is a door block (used to let closed studio doors leak realistically vs thick walls). */
        default boolean isDoor(int x, int y, int z) {
            return false;
        }

        /**
         * Exact ray-vs-voxel-shape transmission coverage (0..1) along segment {@code from -> to}.
         * Allows open soundproof doors and thin wall-mounted acoustic panels to pass unobstructed rays cleanly.
         */
        default float rayTransmissionCoverage(int x, int y, int z, Vec3 from, Vec3 to) {
            return solidCoverage(x, y, z);
        }
    }

    /** One directional early reflection tap extracted from the 3D voxel geometry around the listener. */
    public record EarlyTap(
            float delaySeconds,
            float dirX,
            float dirY,
            float dirZ,
            float gainLow,
            float gainMid,
            float gainHigh
    ) {}

    /** Complete spatial acoustics snapshot computed around the listener. */
    public record Snapshot(
            Vec3 origin,
            RoomProfile profile,
            EarlyTap[] earlyTaps,
            long computedNanos
    ) {
        public static final Snapshot DEFAULT_OUTDOOR = new Snapshot(
                Vec3.ZERO, RoomProfile.OUTDOOR, new EarlyTap[0], 0L);
    }

    /** 3-band occlusion and doorway portal diffraction result for a speaker -> listener path. */
    public record PathResult(
            float directLow,
            float directMid,
            float directHigh,
            float portalLow,
            float portalMid,
            float portalHigh,
            float portalDirX,
            float portalDirY,
            float portalDirZ,
            float portalExtraDelaySec,
            float occlusionFactor
    ) {
        public static final PathResult CLEAR = new PathResult(
                1f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        public static final PathResult BLOCKED = new PathResult(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f);
    }

    /** Occlusion path paired with unloaded-chunk status and best doorway/corridor portal position for sticky tracking. */
    public record CheckedPath(PathResult path, boolean hitUnloaded, @Nullable Vec3 portalPos) {}

    private record RayHit(boolean hit, float distance, int bx, int by, int bz,
                          int nx, int ny, int nz, Material material) {
        static final RayHit MISS = new RayHit(false, MAX_RAY_DIST, 0, 0, 0, 0, 0, 0, Material.DEFAULT);
    }

    private AcousticProbe() {
    }

    /**
     * Thread-safe, chunk-cached {@link VoxelWorld} backed by a Minecraft {@link Level}.
     * Only reads already-loaded chunks (never triggers chunk generation/loading off-thread).
     */
    public static final class LevelVoxelWorld implements VoxelWorld {
        private final Level level;
        private final int minY;
        private final int maxY;
        private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
        private int lastCx = Integer.MIN_VALUE;
        private int lastCz = Integer.MIN_VALUE;
        @Nullable
        private LevelChunk lastChunk;

        public LevelVoxelWorld(Level level) {
            this.level = level;
            this.minY = level.getMinBuildHeight();
            this.maxY = level.getMaxBuildHeight() - 1;
        }

        @Nullable
        private LevelChunk chunk(int x, int z) {
            int cx = x >> 4;
            int cz = z >> 4;
            if (cx != lastCx || cz != lastCz) {
                lastCx = cx;
                lastCz = cz;
                lastChunk = level.getChunkSource().getChunkNow(cx, cz);
            }
            return lastChunk;
        }

        @Override
        public boolean isInBounds(int x, int y, int z) {
            return y >= minY && y <= maxY;
        }

        @Override
        public boolean isChunkLoaded(int x, int z) {
            return chunk(x, z) != null;
        }

        @Override
        public boolean isDoor(int x, int y, int z) {
            if (y < minY || y > maxY) return false;
            LevelChunk c = chunk(x, z);
            if (c == null) return false;
            scratch.set(x, y, z);
            return c.getBlockState(scratch).getBlock() instanceof DoorBlock;
        }

        @Override
        public boolean isOpaque(int x, int y, int z) {
            if (y < minY || y > maxY) return false;
            LevelChunk c = chunk(x, z);
            if (c == null) return false;
            scratch.set(x, y, z);
            BlockState st = c.getBlockState(scratch);
            if (st.isAir()) return false;
            // Open doors (including CMS SoundproofDoorBlock) are open portals, NOT solid walls!
            if (st.getBlock() instanceof DoorBlock && st.hasProperty(DoorBlock.OPEN)) {
                return !st.getValue(DoorBlock.OPEN);
            }
            // Wall-mounted thin acoustic foam panels do not block open room air space
            if (st.getBlock() instanceof AcousticPanelBlock) {
                return false;
            }
            if (st.is(Soundproofing.BLOCKS)) {
                return !st.getShape(c, scratch).isEmpty();
            }
            return st.isCollisionShapeFullBlock(c, scratch) || !st.getFluidState().isEmpty();
        }

        @Override
        public float solidCoverage(int x, int y, int z) {
            if (y < minY || y > maxY) return 0f;
            LevelChunk c = chunk(x, z);
            if (c == null) return 0f;
            scratch.set(x, y, z);
            BlockState st = c.getBlockState(scratch);
            if (st.isAir()) return 0f;
            if (st.getBlock() instanceof DoorBlock && st.hasProperty(DoorBlock.OPEN)) {
                return st.getValue(DoorBlock.OPEN) ? 0f : 1.0f;
            }
            if (st.isCollisionShapeFullBlock(c, scratch)) return 1.0f;
            if (st.is(Soundproofing.BLOCKS)) {
                return st.getShape(c, scratch).isEmpty() ? 0f : 1.0f;
            }
            var shape = st.getCollisionShape(c, scratch);
            if (shape.isEmpty()) return 0f;
            var bounds = shape.bounds();
            double vol = bounds.getXsize() * bounds.getYsize() * bounds.getZsize();
            return (float) MsMath.clamp(vol * 1.4, 0.15, 0.85);
        }

        @Override
        public float rayTransmissionCoverage(int x, int y, int z, Vec3 from, Vec3 to) {
            if (y < minY || y > maxY) return 0f;
            LevelChunk c = chunk(x, z);
            if (c == null) return 0f;
            scratch.set(x, y, z);
            BlockState st = c.getBlockState(scratch);
            if (st.isAir()) return 0f;
            if (st.isCollisionShapeFullBlock(c, scratch)) return 1.0f;
            // Match Soundproofing.transmission(): clip the exact ray against door/panel VoxelShape!
            if (st.getBlock() instanceof DoorBlock && st.hasProperty(DoorBlock.OPEN)) {
                if (st.getValue(DoorBlock.OPEN)) {
                    // Open door: unobstructed doorway is 0 dB; only grazing the folded leaf slightly attenuates
                    return st.getCollisionShape(c, scratch).clip(from, to, scratch) != null ? 0.25f : 0f;
                }
                return st.getShape(c, scratch).clip(from, to, scratch) != null ? 1.0f : 0f;
            }
            if (st.is(Soundproofing.BLOCKS)) {
                return st.getShape(c, scratch).clip(from, to, scratch) != null ? 1.0f : 0f;
            }
            var shape = st.getCollisionShape(c, scratch);
            if (shape.isEmpty()) return 0f;
            if (shape.clip(from, to, scratch) == null) return 0f;
            var bounds = shape.bounds();
            double vol = bounds.getXsize() * bounds.getYsize() * bounds.getZsize();
            return (float) MsMath.clamp(vol * 1.4, 0.15, 0.85);
        }

        @Override
        public boolean isSoundproofSheeted(int x, int y, int z) {
            LevelChunk c = chunk(x, z);
            if (c == null) return false;
            scratch.set(x, y, z);
            return Soundproofing.sheeted(level, scratch);
        }

        @Override
        public Material materialAt(int x, int y, int z) {
            if (y < minY || y > maxY) return Material.DEFAULT;
            LevelChunk c = chunk(x, z);
            if (c == null) return Material.DEFAULT;
            scratch.set(x, y, z);
            BlockState st = c.getBlockState(scratch);
            Material base = AcousticMaterialRegistry.of(st);
            if (Soundproofing.sheeted(level, scratch)) {
                return combineWithSheet(base);
            }
            return base;
        }
    }

    /** Combines a host block's material with an embedded CMS soundproofing insulation sheet. */
    static Material combineWithSheet(Material base) {
        return new Material(
                Math.max(base.absorbLow(), Material.SOUNDPROOF.absorbLow()),
                Math.max(base.absorbMid(), Material.SOUNDPROOF.absorbMid()),
                Math.max(base.absorbHigh(), Material.SOUNDPROOF.absorbHigh()),
                base.transmissionDbLow() + Material.SOUNDPROOF.transmissionDbLow(),
                base.transmissionDbMid() + Material.SOUNDPROOF.transmissionDbMid(),
                base.transmissionDbHigh() + Material.SOUNDPROOF.transmissionDbHigh(),
                Math.max(base.scattering(), Material.SOUNDPROOF.scattering())
        );
    }

    /**
     * Traces 64 multi-bounce acoustic rays from {@code origin} to estimate the surrounding space's
     * physical acoustics and directional early reflections.
     */
    public static Snapshot probe(VoxelWorld world, Vec3 origin) {
        double firstDistSum = 0.0;
        int firstHits = 0;
        double chordDistSum = 0.0;
        int chordHits = 0;
        int totalSegments = 0;
        int escapedSegments = 0;
        // Track upper-hemisphere + horizontal sky escape separately so flat open ground is recognized as ~100% outdoors!
        int upperRays = 0;
        int upperEscaped = 0;

        double absorbLowSum = 0.0;
        double absorbMidSum = 0.0;
        double absorbHighSum = 0.0;
        double absorbWeight = 0.0;

        // Per directional bin accumulators for Early Reflections (tracking vertical-wall hits separately from flat ground)
        double[] binWeight = new double[MAX_EARLY_TAPS];
        double[] binDistSum = new double[MAX_EARLY_TAPS];
        double[] binGainL = new double[MAX_EARLY_TAPS];
        double[] binGainM = new double[MAX_EARLY_TAPS];
        double[] binGainH = new double[MAX_EARLY_TAPS];
        boolean[] binHasWallHit = new boolean[MAX_EARLY_TAPS];

        float nearestWallDist = MAX_RAY_DIST;
        boolean sawWall = false;

        for (int i = 0; i < RAY_COUNT; i++) {
            float ox = (float) origin.x;
            float oy = (float) origin.y;
            float oz = (float) origin.z;
            float dx = RAY_DX[i];
            float dy = RAY_DY[i];
            float dz = RAY_DZ[i];
            boolean isUpperRay = (dy >= -0.05f);
            if (isUpperRay) upperRays++;

            float eLow = 1.0f;
            float eMid = 1.0f;
            float eHigh = 1.0f;
            float pathLen = 0.0f;
            int firstBin = nearestBin(dx, dy, dz);

            for (int bounce = 0; bounce < MAX_BOUNCES; bounce++) {
                totalSegments++;
                RayHit hit = castRay(world, ox, oy, oz, dx, dy, dz, MAX_RAY_DIST);
                if (!hit.hit) {
                    // Ray escaped to open sky / unloaded boundary -> 100% energy loss
                    escapedSegments++;
                    if (isUpperRay && bounce <= 1) {
                        upperEscaped++;
                    }
                    double w = (bounce == 0) ? 1.5 : 1.0;
                    absorbLowSum += 1.0 * w;
                    absorbMidSum += 1.0 * w;
                    absorbHighSum += 1.0 * w;
                    absorbWeight += w;
                    break;
                }
                pathLen += hit.distance;
                if (bounce == 0) {
                    firstDistSum += hit.distance;
                    firstHits++;
                    // Exclude both floor beneath feet and low ceilings directly overhead so jumping never collapses pre-delay!
                    if (dy > -0.45f && dy < 0.45f && hit.distance < nearestWallDist) {
                        nearestWallDist = hit.distance;
                        sawWall = true;
                    }
                } else {
                    chordDistSum += hit.distance;
                    chordHits++;
                }

                Material m = hit.material;
                double w = (bounce == 0) ? 1.2 : 1.0;
                absorbLowSum += m.absorbLow() * w;
                absorbMidSum += m.absorbMid() * w;
                absorbHighSum += m.absorbHigh() * w;
                absorbWeight += w;

                // Air attenuation + surface reflectance along this bounce
                float rLow = (1f - m.absorbLow()) * (float) Math.exp(-AIR_ATTEN_LOW * hit.distance);
                float rMid = (1f - m.absorbMid()) * (float) Math.exp(-AIR_ATTEN_MID * hit.distance);
                float rHigh = (1f - m.absorbHigh()) * (float) Math.exp(-AIR_ATTEN_HIGH * hit.distance);
                eLow *= rLow;
                eMid *= rMid;
                eHigh *= rHigh;

                // Record 1st and 2nd order early reflections (< 28 m -> < 82 ms; never long beat-delay slapbacks)
                if (bounce <= 1 && pathLen >= 1.2f && pathLen <= 28.0f) {
                    float effectivePath = (bounce == 0) ? (hit.distance * 2.0f) : pathLen;
                    if (effectivePath <= 28.0f) {
                        float spreadGain = 1.0f / (1.0f + 0.22f * effectivePath);
                        float orderScale = (bounce == 0) ? 1.0f : 0.35f;
                        float gL = eLow * spreadGain * orderScale;
                        float gM = eMid * spreadGain * orderScale;
                        float gH = eHigh * spreadGain * orderScale;
                        double energy = gM;
                        binWeight[firstBin] += energy;
                        binDistSum[firstBin] += effectivePath * energy;
                        binGainL[firstBin] += gL;
                        binGainM[firstBin] += gM;
                        binGainH[firstBin] += gH;
                        if (Math.abs(hit.ny) < 0.5f) {
                            binHasWallHit[firstBin] = true;
                        }
                    }
                }

                if (eMid < 0.04f) {
                    break;
                }

                // Specular reflection with deterministic pseudo-diffuse perturbation based on scattering
                float hitX = ox + dx * hit.distance + hit.nx * 0.01f;
                float hitY = oy + dy * hit.distance + hit.ny * 0.01f;
                float hitZ = oz + dz * hit.distance + hit.nz * 0.01f;
                float dot = dx * hit.nx + dy * hit.ny + dz * hit.nz;
                float rx = dx - 2f * dot * hit.nx;
                float ry = dy - 2f * dot * hit.ny;
                float rz = dz - 2f * dot * hit.nz;

                float sc = m.scattering() * 0.35f;
                if (sc > 0.01f) {
                    int jitterIdx = (i * 17 + bounce * 31) & (RAY_COUNT - 1);
                    float jx = RAY_DX[jitterIdx];
                    float jy = RAY_DY[jitterIdx];
                    float jz = RAY_DZ[jitterIdx];
                    if (jx * hit.nx + jy * hit.ny + jz * hit.nz < 0f) {
                        jx = -jx; jy = -jy; jz = -jz;
                    }
                    rx = rx * (1f - sc) + jx * sc;
                    ry = ry * (1f - sc) + jy * sc;
                    rz = rz * (1f - sc) + jz * sc;
                    float len = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
                    if (len > 1e-5f) {
                        rx /= len; ry /= len; rz /= len;
                    }
                }
                ox = hitX; oy = hitY; oz = hitZ;
                dx = rx; dy = ry; dz = rz;
            }
        }

        float segSkyRatio = totalSegments > 0 ? (float) escapedSegments / totalSegments : 1.0f;
        float upperSkyRatio = upperRays > 0 ? (float) upperEscaped / upperRays : 1.0f;
        // Blend total ray escape with upper-hemisphere sky visibility so flat open plains report ~0.95-1.00!
        float openSkyRatio = Mth.clamp(Math.max(segSkyRatio, upperSkyRatio * 0.85f + segSkyRatio * 0.15f), 0f, 1f);

        // True wall-to-wall Mean Free Path (l_bar = 4V/S):
        // Higher-order wall-to-wall chords are position-invariant even when standing next to a wall!
        float meanFreePath;
        if (chordHits >= 12) {
            float avgChord = (float) (chordDistSum / chordHits);
            float avgFirst2 = firstHits > 0 ? (float) (2.0 * firstDistSum / firstHits) : avgChord;
            meanFreePath = Mth.clamp(avgChord * 0.80f + avgFirst2 * 0.20f, 1.5f, 96.0f);
        } else if (firstHits > 0) {
            meanFreePath = Mth.clamp((float) (2.0 * firstDistSum / firstHits), 1.5f, 96.0f);
        } else {
            meanFreePath = 64.0f;
        }

        float alphaL = absorbWeight > 0 ? (float) (absorbLowSum / absorbWeight) : 1.0f;
        float alphaM = absorbWeight > 0 ? (float) (absorbMidSum / absorbWeight) : 1.0f;
        float alphaH = absorbWeight > 0 ? (float) (absorbHighSum / absorbWeight) : 1.0f;

        float effAlphaL = Mth.clamp(alphaL + BASE_DIFFUSE_ABSORB * (1f - openSkyRatio), 0.03f, 0.995f);
        float effAlphaM = Mth.clamp(alphaM + BASE_DIFFUSE_ABSORB * (1f - openSkyRatio), 0.04f, 0.995f);
        float effAlphaH = Mth.clamp(alphaH + BASE_DIFFUSE_ABSORB * (1f - openSkyRatio), 0.05f, 0.995f);

        // Eyring reverberation formula with mean free path l_bar = 4V/S and frequency-dependent air absorption:
        // RT60 = (0.04025 * l_bar) / (-ln(1 - alpha) + m_air * l_bar)
        float rt60Low = eyringRt60(meanFreePath, effAlphaL, AIR_ATTEN_LOW);
        float rt60Mid = eyringRt60(meanFreePath, effAlphaM, AIR_ATTEN_MID);
        float rt60High = eyringRt60(meanFreePath, effAlphaH, AIR_ATTEN_HIGH);

        // True outdoor suppression: when overhead sky is largely open (> 60%), late hall reverberation drops to 0!
        float enclosure = Mth.clamp(1.0f - upperSkyRatio * 1.45f, 0f, 1f) * Mth.clamp(1.0f - segSkyRatio * 1.15f, 0f, 1f);
        float enclosureCurve = (float) Math.pow(enclosure, 1.35);
        if (upperSkyRatio > 0.60f) {
            // Keep open-air RT60 crisp and short so outdoors never sounds like a hall
            float outdoorDamp = Mth.clamp(1.0f - (upperSkyRatio - 0.60f) / 0.35f, 0.15f, 1.0f);
            rt60Low = Math.max(0.10f, rt60Low * outdoorDamp);
            rt60Mid = Math.max(0.08f, rt60Mid * outdoorDamp);
            rt60High = Math.max(0.06f, rt60High * outdoorDamp);
        }

        // Pre-delay from lateral/ceiling room scale (natural concert-hall range: 4..48 ms, never rhythmic echo)
        float wallDelayMs = sawWall ? (nearestWallDist * 1.4f / SPEED_OF_SOUND) * 1000.0f : 22.0f;
        float mfpDelayMs = (meanFreePath * 0.50f / SPEED_OF_SOUND) * 1000.0f;
        float preDelayMs = Mth.clamp(wallDelayMs * 0.45f + mfpDelayMs * 0.55f, 4.0f, 48.0f);

        // Rich, palpable room life in small/medium rooms (like 10x10!), grand in halls, completely dry on open ground!
        float reflectivity = 1.0f - effAlphaM;
        float sizeFactor = Mth.clamp((meanFreePath - 1.5f) / 14.0f, 0.35f, 1.0f);
        float earlyLevel = upperSkyRatio > 0.88f
                ? 0.0f
                : Mth.clamp((0.22f + 0.68f * reflectivity) * (0.10f + 0.90f * enclosure), 0.0f, 0.85f);
        float lateLevel = enclosureCurve <= 0.01f
                ? 0.0f
                : Mth.clamp(enclosureCurve * (0.20f + 0.68f * reflectivity) * (0.52f + 0.48f * sizeFactor), 0.0f, 0.82f);

        RoomProfile profile = new RoomProfile(
                rt60Low, rt60Mid, rt60High, preDelayMs, earlyLevel, lateLevel, openSkyRatio, meanFreePath);

        // Extract directional Early Reflection taps:
        // Outdoors (upperSkyRatio > 0.55), omit flat-ground hits so open grass/plains produce ZERO fake room echoes!
        boolean onlyVerticalWalls = upperSkyRatio > 0.55f;
        int tapCount = 0;
        double totalMidGain = 0.0;
        float norm = 3.6f / RAY_COUNT;
        for (int b = 0; b < MAX_EARLY_TAPS; b++) {
            if (onlyVerticalWalls && !binHasWallHit[b]) continue;
            if (binWeight[b] > 1e-4) {
                tapCount++;
                totalMidGain += binGainM[b] * norm;
            }
        }
        // On open plains with zero vertical walls -> earlyLevel = 0.0; outdoor stage with a nearby wall -> subtle slapback
        if (onlyVerticalWalls && tapCount == 0) {
            earlyLevel = 0.0f;
            profile = new RoomProfile(rt60Low, rt60Mid, rt60High, preDelayMs, 0.0f, lateLevel, openSkyRatio, meanFreePath);
        } else if (onlyVerticalWalls && tapCount > 0 && earlyLevel < 0.10f) {
            earlyLevel = 0.10f;
            profile = new RoomProfile(rt60Low, rt60Mid, rt60High, preDelayMs, earlyLevel, lateLevel, openSkyRatio, meanFreePath);
        }
        float ceilingScale = totalMidGain > 0.60 ? (float) (0.60 / totalMidGain) : 1.0f;
        float tapScale = norm * ceilingScale;
        EarlyTap[] taps = new EarlyTap[tapCount];
        int idx = 0;
        for (int b = 0; b < MAX_EARLY_TAPS; b++) {
            if (onlyVerticalWalls && !binHasWallHit[b]) continue;
            if (binWeight[b] <= 1e-4) continue;
            float avgPath = (float) (binDistSum[b] / binWeight[b]);
            float delaySec = Mth.clamp(avgPath / SPEED_OF_SOUND, 0.004f, 0.075f);
            taps[idx++] = new EarlyTap(
                    delaySec,
                    BIN_X[b], BIN_Y[b], BIN_Z[b],
                    Math.min(0.26f, (float) binGainL[b] * tapScale),
                    Math.min(0.26f, (float) binGainM[b] * tapScale),
                    Math.min(0.26f, (float) binGainH[b] * tapScale)
            );
        }

        return new Snapshot(origin, profile, taps, System.nanoTime());
    }

    static float eyringRt60(float meanFreePath, float alpha, float airAtten) {
        double denom = -Math.log(1.0 - alpha) + airAtten * meanFreePath;
        if (denom <= 1e-4) return 7.5f;
        float rt = (float) ((0.04025 * meanFreePath) / denom);
        return Mth.clamp(rt, 0.08f, 7.5f);
    }

    /**
     * Traces 3-band occlusion along the direct path from {@code speaker} to {@code listener},
     * and when occluded searches nearby open doorway/corridor portals (and closed studio doors when
     * embedded in heavier soundproofed walls) on the blocking wall plane.
     */
    public static PathResult tracePath(VoxelWorld world, Vec3 speaker, Vec3 listener) {
        return tracePathChecked(world, speaker, listener).path();
    }

    /**
     * Same as {@link #tracePath}, additionally reporting whether the ray crossed any unloaded chunk
     * so callers can combine with server-authoritative remote occlusion and never bleed through unloaded walls.
     */
    public static CheckedPath tracePathChecked(VoxelWorld world, Vec3 speaker, Vec3 listener) {
        return tracePathChecked(world, speaker, listener, null);
    }

    /**
     * Hallway-aware 3-band occlusion & doorway diffraction trace with optional {@code stickyPortalHint}
     * (the speaker's previously tracked doorway/corridor opening). Prevents 45-degree axis flips,
     * room-partition wall traps, and vertical jump-lintel dropouts when walking or jumping down corridors.
     */
    public static CheckedPath tracePathChecked(VoxelWorld world, Vec3 speaker, Vec3 listener,
                                               @Nullable Vec3 stickyPortalHint) {
        int[] firstHit = new int[] { Integer.MIN_VALUE, 0, 0 };
        boolean[] directUnloaded = new boolean[] { false };
        float[] directDb = traceSegmentDb(world, speaker, listener, true, firstHit, directUnloaded);
        float dLow = dbToGain(-directDb[0]);
        float dMid = dbToGain(-directDb[1]);
        float dHigh = dbToGain(-directDb[2]);
        float occFactor = Mth.clamp(directDb[1] / 36.0f, 0f, 1f);

        if (directDb[1] < 6.0f) {
            return new CheckedPath(
                    new PathResult(dLow, dMid, dHigh, 0f, 0f, 0f, 0f, 0f, 0f, 0f, occFactor),
                    directUnloaded[0],
                    stickyPortalHint);
        }

        double directDist = speaker.distanceTo(listener);
        Vec3 dir = directDist > 1e-4 ? listener.subtract(speaker).scale(1.0 / directDist) : new Vec3(1, 0, 0);

        int hitX = firstHit[0] != Integer.MIN_VALUE ? firstHit[0] : Mth.floor((speaker.x + listener.x) * 0.5);
        int hitY = firstHit[0] != Integer.MIN_VALUE ? firstHit[1] : Mth.floor((speaker.y + listener.y) * 0.5);
        int hitZ = firstHit[0] != Integer.MIN_VALUE ? firstHit[2] : Mth.floor((speaker.z + listener.z) * 0.5);

        PortalBest best = new PortalBest();
        boolean allowClosedDoorLeak = directDb[1] >= 22.0f;
        boolean[] portalUnloaded = new boolean[1];

        // 0. Sticky portal verification: keep open karaoke/corridor doorways locked smoothly even 15-25 blocks
        //    down the hallway past partition walls, 45-degree angles, or vertical jump lintels!
        if (stickyPortalHint != null && stickyPortalHint.distanceToSqr(speaker) <= 32.0 * 32.0) {
            int sx = Mth.floor(stickyPortalHint.x);
            int sy = Mth.floor(stickyPortalHint.y);
            int sz = Mth.floor(stickyPortalHint.z);
            if (world.isInBounds(sx, sy, sz) && world.isChunkLoaded(sx, sz)) {
                evaluatePortalVoxel(world, speaker, listener, directDist, directDb,
                        sx, sy, sz, allowClosedDoorLeak, portalUnloaded, best);
            }
        }

        // 1. Dual-axis wall-plane sweep around firstHit (checks BOTH X-wall and Z-wall so crossing 45 deg never
        //    drops a hallway doorway!), plus downward vertical offsets (-1, -2) for jumping above a 2-block lintel!
        int primaryAxis = Math.abs(dir.x) >= Math.abs(dir.z) ? 0 : 2;
        int secondaryAxis = (primaryAxis == 0) ? 2 : 0;
        int[] budget = { 0 };
        sweepWallPlane(world, speaker, listener, directDist, directDb,
                hitX, hitY, hitZ, primaryAxis, 8, allowClosedDoorLeak, portalUnloaded, budget, 22, best);
        if (best.bestDbM > 2.0f) {
            sweepWallPlane(world, speaker, listener, directDist, directDb,
                    hitX, hitY, hitZ, secondaryAxis, 6, allowClosedDoorLeak, portalUnloaded, budget, 34, best);
        }

        // 2. Speaker-anchored room-exit scan: when firstHit landed on an inter-room partition wall or 15+ blocks
        //    down a hallway, find the speaker room's own hallway wall (within 1..7 blocks of the speaker) and
        //    locate its open door so approaching/passing open rooms down a corridor NEVER cuts out!
        if (best.bestDbM > 2.0f) {
            int spX = Mth.floor(speaker.x);
            int spY = Mth.floor(speaker.y);
            int spZ = Mth.floor(speaker.z);
            int stepX = dir.x >= 0 ? 1 : -1;
            int stepZ = dir.z >= 0 ? 1 : -1;
            // Probe speaker -> ±X room wall and sweep along Z for doorway
            int wallX = findWallAlongAxis(world, spX, spY, spZ, stepX, 0, 7);
            if (wallX != Integer.MIN_VALUE) {
                int[] roomBudget = { 0 };
                sweepWallPlane(world, speaker, listener, directDist, directDb,
                        wallX, spY, spZ, 0, 6, allowClosedDoorLeak, portalUnloaded, roomBudget, 16, best);
            }
            // Probe speaker -> ±Z room wall and sweep along X for doorway
            if (best.bestDbM > 2.0f) {
                int wallZ = findWallAlongAxis(world, spX, spY, spZ, 0, stepZ, 7);
                if (wallZ != Integer.MIN_VALUE) {
                    int[] roomBudget = { 0 };
                    sweepWallPlane(world, speaker, listener, directDist, directDb,
                            spX, spY, wallZ, 2, 6, allowClosedDoorLeak, portalUnloaded, roomBudget, 16, best);
                }
            }
        }

        // 3. Fallback corner probe near listener (handles simple single-corner bends)
        if (best.score < 0.35f) {
            double[][] cornerOffsets = {
                    { 2.0, 0, 0 }, { -2.0, 0, 0 }, { 0, 0, 2.0 }, { 0, 0, -2.0 },
                    { 0, -1.0, 0 }, { 2.0, 0, 2.0 }, { -2.0, 0, 2.0 }, { 2.0, 0, -2.0 }, { -2.0, 0, -2.0 }
            };
            for (double[] off : cornerOffsets) {
                int wx = Mth.floor(listener.x + off[0]);
                int wy = Mth.floor(listener.y + off[1]);
                int wz = Mth.floor(listener.z + off[2]);
                if (!world.isInBounds(wx, wy, wz) || !world.isChunkLoaded(wx, wz) || world.isOpaque(wx, wy, wz)) continue;
                Vec3 wp = new Vec3(wx + 0.5, wy + 0.5, wz + 0.5);
                portalUnloaded[0] = false;
                float[] segA = traceSegmentDb(world, speaker, wp, true, null, portalUnloaded);
                if (portalUnloaded[0] || segA[1] >= directDb[1] - 3.0f) continue;
                float[] segB = traceSegmentDb(world, wp, listener, false, null, portalUnloaded);
                if (portalUnloaded[0]) continue;
                float totalDbL = segA[0] + segB[0];
                float totalDbM = segA[1] + segB[1];
                float totalDbH = segA[2] + segB[2];
                if (totalDbM >= directDb[1] - 3.0f) continue;

                double detourDist = speaker.distanceTo(wp) + wp.distanceTo(listener);
                float extraDist = (float) Math.max(0.0, detourDist - directDist);
                float detourAtten = 1.0f / (1.0f + extraDist * 0.20f);
                float gL = dbToGain(-totalDbL) * detourAtten * 0.92f;
                float gM = dbToGain(-totalDbM) * detourAtten * 0.80f;
                float gH = dbToGain(-totalDbH) * detourAtten * 0.68f;
                best.offer(wp, gL, gM, gH, extraDist, totalDbM);
            }
        }

        // 4. Multi-corner (2nd/3rd-order) bi-directional 3D voxel A* diffraction:
        //    Handles L-shaped / U-shaped hallways (e.g. open karaoke room -> hallway -> L-corner -> listener)
        //    even when 2+ walls block line of sight and the player has NEVER walked in front of the door first!
        if (best.bestDbM > 2.0f && directDist <= 42.0) {
            findMultiCornerDiffraction(world, speaker, listener, directDist, best);
        }

        if (best.portal == null || (best.pM <= dMid * 0.35f && best.pL <= dLow * 0.35f)) {
            return new CheckedPath(
                    new PathResult(dLow, dMid, dHigh, 0f, 0f, 0f, 0f, 0f, 0f, 0f, occFactor),
                    directUnloaded[0],
                    null);
        }

        Vec3 audibleCorner = best.audiblePortal != null ? best.audiblePortal : best.portal;
        Vec3 toPortal = audibleCorner.subtract(listener);
        double len = toPortal.length();
        float pdx = 0f, pdy = 0f, pdz = 0f;
        if (len > 1e-4) {
            pdx = (float) (toPortal.x / len);
            pdy = (float) (toPortal.y / len);
            pdz = (float) (toPortal.z / len);
        }
        return new CheckedPath(
                new PathResult(
                        dLow, dMid, dHigh,
                        best.pL, best.pM, best.pH,
                        pdx, pdy, pdz,
                        best.extraDist / SPEED_OF_SOUND,
                        occFactor
                ),
                directUnloaded[0],
                best.portal);
    }

    private static final class PortalBest {
        /** Sticky doorway anchor (first exit near speaker for fast 1st-order re-check). */
        Vec3 portal;
        /** Audible corner nearest listener (direction sound bends from around L-hallway corners). */
        Vec3 audiblePortal;
        float score;
        float pL, pM, pH;
        float extraDist;
        float bestDbM = Float.POSITIVE_INFINITY;

        void offer(Vec3 wp, float gL, float gM, float gH, float extra, float totalDbM) {
            offer(wp, wp, gL, gM, gH, extra, totalDbM);
        }

        void offer(Vec3 stickyWp, Vec3 audibleWp, float gL, float gM, float gH, float extra, float totalDbM) {
            float sc = 0.65f * gM + 0.35f * gL;
            if (sc > score) {
                score = sc;
                portal = stickyWp;
                audiblePortal = audibleWp;
                pL = gL;
                pM = gM;
                pH = gH;
                extraDist = extra;
                bestDbM = totalDbM;
            }
        }
    }

    /** Compact primitive min-heap for zero-boxing 3D voxel A* diffraction search. */
    private static final class LongMinHeap {
        private long[] keys;
        private int[] prios;
        private int size;

        LongMinHeap(int initialCap) {
            this.keys = new long[initialCap];
            this.prios = new int[initialCap];
        }

        boolean isEmpty() {
            return size == 0;
        }

        void push(long key, int prio) {
            if (size == keys.length) {
                int next = keys.length * 2;
                long[] nk = new long[next];
                int[] np = new int[next];
                System.arraycopy(keys, 0, nk, 0, size);
                System.arraycopy(prios, 0, np, 0, size);
                keys = nk;
                prios = np;
            }
            int i = size++;
            while (i > 0) {
                int p = (i - 1) >>> 1;
                if (prios[p] <= prio) break;
                keys[i] = keys[p];
                prios[i] = prios[p];
                i = p;
            }
            keys[i] = key;
            prios[i] = prio;
        }

        long popKey() {
            long root = keys[0];
            int lastIdx = --size;
            if (lastIdx > 0) {
                long lk = keys[lastIdx];
                int lp = prios[lastIdx];
                int i = 0;
                int half = size >>> 1;
                while (i < half) {
                    int c = (i << 1) + 1;
                    int r = c + 1;
                    if (r < size && prios[r] < prios[c]) c = r;
                    if (lp <= prios[c]) break;
                    keys[i] = keys[c];
                    prios[i] = prios[c];
                    i = c;
                }
                keys[i] = lk;
                prios[i] = lp;
            }
            return root;
        }
    }

    private static final int[] DIR_X = { 1, -1, 0, 0, 0, 0 };
    private static final int[] DIR_Y = { 0, 0, 0, 0, 1, -1 };
    private static final int[] DIR_Z = { 0, 0, 1, -1, 0, 0 };

    /**
     * Bounded bi-directional 3D voxel A* through open air/doorways with greedy line-of-sight string-pulling.
     * Exits in ~12 us if either room is sealed, and finds multi-corner hallway diffraction paths (L/U/Z corridors,
     * stairs, vestibules) in ~20-40 us without requiring the player to walk past the door first!
     */
    private static void findMultiCornerDiffraction(VoxelWorld world, Vec3 speaker, Vec3 listener,
                                                   double directDist, PortalBest best) {
        int sx = Mth.floor(speaker.x), sy = Mth.floor(speaker.y), sz = Mth.floor(speaker.z);
        int gx = Mth.floor(listener.x), gy = Mth.floor(listener.y), gz = Mth.floor(listener.z);
        if (!world.isChunkLoaded(sx, sz) || !world.isChunkLoaded(gx, gz)) return;

        long startKey = BlockPos.asLong(sx, sy, sz);
        long goalKey = BlockPos.asLong(gx, gy, gz);
        if (startKey == goalKey) return;

        int minX = Math.min(sx, gx) - 10, maxX = Math.max(sx, gx) + 10;
        int minY = Math.min(sy, gy) - 4, maxY = Math.max(sy, gy) + 5;
        int minZ = Math.min(sz, gz) - 10, maxZ = Math.max(sz, gz) + 10;
        int maxSteps = Math.min(54, (int) Math.ceil(directDist) + 24);
        final int maxExpPerSide = 260;

        Long2IntOpenHashMap gFwd = new Long2IntOpenHashMap(128);
        Long2IntOpenHashMap gBwd = new Long2IntOpenHashMap(128);
        gFwd.defaultReturnValue(Integer.MAX_VALUE);
        gBwd.defaultReturnValue(Integer.MAX_VALUE);
        Long2LongOpenHashMap parentFwd = new Long2LongOpenHashMap(128);
        Long2LongOpenHashMap parentBwd = new Long2LongOpenHashMap(128);
        parentFwd.defaultReturnValue(Long.MIN_VALUE);
        parentBwd.defaultReturnValue(Long.MIN_VALUE);

        LongMinHeap openFwd = new LongMinHeap(128);
        LongMinHeap openBwd = new LongMinHeap(128);
        gFwd.put(startKey, 0);
        gBwd.put(goalKey, 0);
        openFwd.push(startKey, manhattan(sx, sy, sz, gx, gy, gz));
        openBwd.push(goalKey, manhattan(gx, gy, gz, sx, sy, sz));

        long meetKey = Long.MIN_VALUE;
        int bestMeetCost = Integer.MAX_VALUE;
        int expFwd = 0, expBwd = 0;

        while (!openFwd.isEmpty() && !openBwd.isEmpty() && (expFwd < maxExpPerSide || expBwd < maxExpPerSide)) {
            boolean expandForward = expFwd <= expBwd && expFwd < maxExpPerSide;
            if (!expandForward && expBwd >= maxExpPerSide) expandForward = true;

            if (expandForward) {
                long cur = openFwd.popKey();
                int curG = gFwd.get(cur);
                if (curG >= bestMeetCost || curG >= maxSteps) continue;
                expFwd++;
                int cx = BlockPos.getX(cur), cy = BlockPos.getY(cur), cz = BlockPos.getZ(cur);
                for (int d = 0; d < 6; d++) {
                    int nx = cx + DIR_X[d], ny = cy + DIR_Y[d], nz = cz + DIR_Z[d];
                    if (nx < minX || nx > maxX || ny < minY || ny > maxY || nz < minZ || nz > maxZ) continue;
                    long nk = BlockPos.asLong(nx, ny, nz);
                    if (nk != goalKey && (!world.isInBounds(nx, ny, nz) || !world.isChunkLoaded(nx, nz) || world.isOpaque(nx, ny, nz))) {
                        continue;
                    }
                    int ng = curG + 1;
                    if (ng < gFwd.get(nk)) {
                        gFwd.put(nk, ng);
                        parentFwd.put(nk, cur);
                        int otherG = gBwd.get(nk);
                        if (otherG != Integer.MAX_VALUE && ng + otherG < bestMeetCost) {
                            bestMeetCost = ng + otherG;
                            meetKey = nk;
                        }
                        if (ng < bestMeetCost && ng < maxSteps) {
                            openFwd.push(nk, ng + manhattan(nx, ny, nz, gx, gy, gz));
                        }
                    }
                }
            } else {
                long cur = openBwd.popKey();
                int curG = gBwd.get(cur);
                if (curG >= bestMeetCost || curG >= maxSteps) continue;
                expBwd++;
                int cx = BlockPos.getX(cur), cy = BlockPos.getY(cur), cz = BlockPos.getZ(cur);
                for (int d = 0; d < 6; d++) {
                    int nx = cx + DIR_X[d], ny = cy + DIR_Y[d], nz = cz + DIR_Z[d];
                    if (nx < minX || nx > maxX || ny < minY || ny > maxY || nz < minZ || nz > maxZ) continue;
                    long nk = BlockPos.asLong(nx, ny, nz);
                    if (nk != startKey && (!world.isInBounds(nx, ny, nz) || !world.isChunkLoaded(nx, nz) || world.isOpaque(nx, ny, nz))) {
                        continue;
                    }
                    int ng = curG + 1;
                    if (ng < gBwd.get(nk)) {
                        gBwd.put(nk, ng);
                        parentBwd.put(nk, cur);
                        int otherG = gFwd.get(nk);
                        if (otherG != Integer.MAX_VALUE && ng + otherG < bestMeetCost) {
                            bestMeetCost = ng + otherG;
                            meetKey = nk;
                        }
                        if (ng < bestMeetCost && ng < maxSteps) {
                            openBwd.push(nk, ng + manhattan(nx, ny, nz, sx, sy, sz));
                        }
                    }
                }
            }
            if (meetKey != Long.MIN_VALUE && bestMeetCost <= directDist + 10) {
                break;
            }
        }

        if (meetKey == Long.MIN_VALUE) return;

        // Reconstruct voxel path: speaker -> ... -> meet -> ... -> listener
        List<Vec3> rawPts = new ArrayList<>(bestMeetCost + 2);
        List<Long> fwdChain = new ArrayList<>();
        for (long k = meetKey; k != Long.MIN_VALUE; k = parentFwd.get(k)) {
            fwdChain.add(k);
            if (k == startKey) break;
        }
        rawPts.add(speaker);
        for (int i = fwdChain.size() - 2; i >= 0; i--) {
            long k = fwdChain.get(i);
            if (k != goalKey) {
                rawPts.add(new Vec3(BlockPos.getX(k) + 0.5, BlockPos.getY(k) + 0.5, BlockPos.getZ(k) + 0.5));
            }
        }
        for (long k = parentBwd.get(meetKey); k != Long.MIN_VALUE && k != goalKey; k = parentBwd.get(k)) {
            rawPts.add(new Vec3(BlockPos.getX(k) + 0.5, BlockPos.getY(k) + 0.5, BlockPos.getZ(k) + 0.5));
        }
        rawPts.add(listener);

        // Greedy line-of-sight string-pulling -> exact geometric corners (doorway + L-hallway corner, etc.)
        List<Vec3> pulled = new ArrayList<>(6);
        pulled.add(rawPts.get(0));
        boolean[] unload = new boolean[1];
        int curIdx = 0;
        int lastIdx = rawPts.size() - 1;
        while (curIdx < lastIdx) {
            int nextIdx = curIdx + 1;
            for (int probe = lastIdx; probe > curIdx + 1; probe--) {
                unload[0] = false;
                float[] seg = traceSegmentDb(world, rawPts.get(curIdx), rawPts.get(probe), curIdx == 0, null, unload);
                if (!unload[0] && seg[1] < 2.0f) {
                    nextIdx = probe;
                    break;
                }
            }
            pulled.add(rawPts.get(nextIdx));
            curIdx = nextIdx;
        }

        if (pulled.size() < 3) return;
        double geomDist = 0.0;
        for (int i = 1; i < pulled.size(); i++) {
            geomDist += pulled.get(i - 1).distanceTo(pulled.get(i));
        }
        int bends = pulled.size() - 2; // 1 = doorway, 2 = doorway + L-corner, 3 = Z/U-corridor
        float extraDist = (float) Math.max(0.0, geomDist - directDist);
        float detourAtten = 1.0f / (1.0f + extraDist * 0.18f);
        float bendL = (float) Math.pow(0.86, Math.max(0, bends - 1));
        float bendM = (float) Math.pow(0.76, Math.max(0, bends - 1));
        float bendH = (float) Math.pow(0.56, Math.max(0, bends - 1));
        float gL = detourAtten * 0.94f * bendL;
        float gM = detourAtten * 0.84f * bendM;
        float gH = detourAtten * 0.72f * bendH;
        Vec3 stickyExit = pulled.get(1);                  // first opening near speaker
        Vec3 audibleCorner = pulled.get(pulled.size() - 2); // final corner nearest listener (exact perceived direction!)
        best.offer(stickyExit, audibleCorner, gL, gM, gH, extraDist, 0f);
    }

    private static int manhattan(int x1, int y1, int z1, int x2, int y2, int z2) {
        return Math.abs(x1 - x2) + Math.abs(y1 - y2) + Math.abs(z1 - z2);
    }

    private static int findWallAlongAxis(VoxelWorld world, int spX, int spY, int spZ, int stepX, int stepZ, int maxDist) {
        for (int d = 1; d <= maxDist; d++) {
            int x = spX + stepX * d;
            int z = spZ + stepZ * d;
            if (!world.isInBounds(x, spY, z) || !world.isChunkLoaded(x, z)) return Integer.MIN_VALUE;
            if (world.isOpaque(x, spY, z) || world.isDoor(x, spY, z)) {
                return stepX != 0 ? x : z;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static void sweepWallPlane(VoxelWorld world, Vec3 speaker, Vec3 listener,
                                       double directDist, float[] directDb,
                                       int anchorX, int anchorY, int anchorZ,
                                       int wallAxis, int maxLat, boolean allowClosedDoorLeak,
                                       boolean[] portalUnloaded, int[] tested, int maxTests, PortalBest best) {
        int[] verticalOffsets = { 0, -1, 1, -2, 2 };
        for (int dist = 0; dist <= maxLat && tested[0] < maxTests; dist++) {
            int signCount = (dist == 0) ? 1 : 2;
            for (int s = 0; s < signCount && tested[0] < maxTests; s++) {
                int lat = (s == 0) ? dist : -dist;
                for (int vIdx = 0; vIdx < verticalOffsets.length && tested[0] < maxTests; vIdx++) {
                    int vert = verticalOffsets[vIdx];
                    if (vIdx >= 3 && dist > 3) continue;
                    int wx = (wallAxis == 0) ? anchorX : anchorX + lat;
                    int wy = anchorY + vert;
                    int wz = (wallAxis == 0) ? anchorZ + lat : anchorZ;
                    if (!world.isInBounds(wx, wy, wz) || !world.isChunkLoaded(wx, wz)) continue;
                    boolean opaque = world.isOpaque(wx, wy, wz);
                    boolean isDoor = world.isDoor(wx, wy, wz);
                    if (opaque && !(allowClosedDoorLeak && isDoor)) continue;
                    // Skip featureless mid-hallway air far from walls so test budget focuses on actual doors/openings!
                    if (!opaque && !isDoor && !hasAdjacentOpaque(world, wx, wy, wz)) continue;
                    tested[0]++;
                    if (evaluatePortalVoxel(world, speaker, listener, directDist, directDb,
                            wx, wy, wz, allowClosedDoorLeak, portalUnloaded, best)) {
                        // Found a clean unobstructed opening in this column; skip other heights in same doorway
                        break;
                    }
                }
            }
        }
    }

    private static boolean hasAdjacentOpaque(VoxelWorld world, int x, int y, int z) {
        return world.isOpaque(x + 1, y, z) || world.isOpaque(x - 1, y, z)
                || world.isOpaque(x, y, z + 1) || world.isOpaque(x, y, z - 1)
                || world.isOpaque(x, y + 1, z);
    }

    /** Evaluates a single doorway/opening voxel using its wall's true perpendicular normal. Returns true if unobstructed. */
    private static boolean evaluatePortalVoxel(VoxelWorld world, Vec3 speaker, Vec3 listener,
                                               double directDist, float[] directDb,
                                               int wx, int wy, int wz, boolean allowClosedDoorLeak,
                                               boolean[] portalUnloaded, PortalBest best) {
        boolean opaque = world.isOpaque(wx, wy, wz);
        boolean closedDoor = false;
        if (opaque) {
            if (allowClosedDoorLeak && world.isDoor(wx, wy, wz)) {
                closedDoor = true;
            } else {
                return false;
            }
        }
        // Determine the true wall normal of this doorway from adjacent jamb walls (never flips at 45 deg!):
        // Solid jambs on Z±1 => X-normal wall; solid jambs on X±1 => Z-normal wall.
        boolean jambZ = world.isOpaque(wx, wy, wz - 1) || world.isOpaque(wx, wy, wz + 1);
        boolean jambX = world.isOpaque(wx - 1, wy, wz) || world.isOpaque(wx + 1, wy, wz);
        Vec3 wp = new Vec3(wx + 0.5, wy + 0.5, wz + 0.5);
        Vec3 step;
        if (jambZ && !jambX) {
            step = new Vec3((listener.x >= speaker.x ? 1.0 : -1.0) * 0.65, 0, 0);
        } else if (jambX && !jambZ) {
            step = new Vec3(0, 0, (listener.z >= speaker.z ? 1.0 : -1.0) * 0.65);
        } else {
            double dx = listener.x - speaker.x;
            double dz = listener.z - speaker.z;
            step = Math.abs(dx) >= Math.abs(dz)
                    ? new Vec3(Math.signum(dx) * 0.65, 0, 0)
                    : new Vec3(0, 0, Math.signum(dz) * 0.65);
        }
        Vec3 entry = wp.subtract(step);
        Vec3 exit = wp.add(step);
        int ex1 = Mth.floor(entry.x), ey1 = Mth.floor(entry.y), ez1 = Mth.floor(entry.z);
        int ex2 = Mth.floor(exit.x), ey2 = Mth.floor(exit.y), ez2 = Mth.floor(exit.z);
        if (world.isOpaque(ex1, ey1, ez1) || world.isOpaque(ex2, ey2, ez2)) {
            if (closedDoor) return false;
            entry = wp;
            exit = wp;
        }
        portalUnloaded[0] = false;
        float[] segA = traceSegmentDb(world, speaker, entry, true, null, portalUnloaded);
        if (portalUnloaded[0] || segA[1] >= directDb[1] - 3.0f) return false;
        float[] segB = traceSegmentDb(world, exit, listener, false, null, portalUnloaded);
        if (portalUnloaded[0]) return false;

        float doorL = 0f, doorM = 0f, doorH = 0f;
        if (closedDoor) {
            Material dm = world.materialAt(wx, wy, wz);
            doorL = dm.transmissionDbLow();
            doorM = dm.transmissionDbMid();
            doorH = dm.transmissionDbHigh();
        }
        float totalDbL = segA[0] + segB[0] + doorL;
        float totalDbM = segA[1] + segB[1] + doorM;
        float totalDbH = segA[2] + segB[2] + doorH;
        if (totalDbM >= directDb[1] - 3.0f) return false;

        double detourDist = speaker.distanceTo(wp) + wp.distanceTo(listener);
        float extraDist = (float) Math.max(0.0, detourDist - directDist);
        float detourAtten = 1.0f / (1.0f + extraDist * 0.20f);
        float gL = dbToGain(-totalDbL) * detourAtten * 0.94f;
        float gM = dbToGain(-totalDbM) * detourAtten * 0.84f;
        float gH = dbToGain(-totalDbH) * detourAtten * (closedDoor ? 0.62f : 0.74f);
        best.offer(wp, gL, gM, gH, extraDist, totalDbM);
        return totalDbM < 2.0f;
    }

    /**
     * Combines local client occlusion (immediate loaded blocks near the player) with authoritative
     * server remote occlusion (placed blocks in client-unloaded chunks), taking the more occluded result
     * so neither local walls nor remote buildings can ever be bypassed.
     */
    public static PathResult combineMoreOccluded(PathResult local, PathResult remote) {
        float dL = Math.min(local.directLow(), remote.directLow());
        float dM = Math.min(local.directMid(), remote.directMid());
        float dH = Math.min(local.directHigh(), remote.directHigh());
        float occ = Math.max(local.occlusionFactor(), remote.occlusionFactor());
        // If remote server occlusion is heavier, adopt its portal (if any) attenuated by any local blocking wall
        if (remote.occlusionFactor() >= local.occlusionFactor()) {
            float localDirectRatioL = Math.min(1f, local.directLow());
            float localDirectRatioM = Math.min(1f, local.directMid());
            float localDirectRatioH = Math.min(1f, local.directHigh());
            return new PathResult(
                    dL, dM, dH,
                    remote.portalLow() * localDirectRatioL,
                    remote.portalMid() * localDirectRatioM,
                    remote.portalHigh() * localDirectRatioH,
                    remote.portalDirX(), remote.portalDirY(), remote.portalDirZ(),
                    remote.portalExtraDelaySec(), occ);
        }
        return new PathResult(
                dL, dM, dH,
                local.portalLow() * Math.min(1f, remote.directLow()),
                local.portalMid() * Math.min(1f, remote.directMid()),
                local.portalHigh() * Math.min(1f, remote.directHigh()),
                local.portalDirX(), local.portalDirY(), local.portalDirZ(),
                local.portalExtraDelaySec(), occ);
    }

    /** 3D Amanatides-Woo DDA transmission loss trace returning [dbLow, dbMid, dbHigh]. */
    static float[] traceSegmentDb(VoxelWorld world, Vec3 from, Vec3 to, boolean skipStartBlock,
                                  @Nullable int[] firstHitOut) {
        return traceSegmentDb(world, from, to, skipStartBlock, firstHitOut, null);
    }

    static float[] traceSegmentDb(VoxelWorld world, Vec3 from, Vec3 to, boolean skipStartBlock,
                                  @Nullable int[] firstHitOut, @Nullable boolean[] hitUnloadedOut) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.05) {
            return new float[] {0f, 0f, 0f};
        }
        int x = Mth.floor(from.x);
        int y = Mth.floor(from.y);
        int z = Mth.floor(from.z);
        int endX = Mth.floor(to.x);
        int endY = Mth.floor(to.y);
        int endZ = Mth.floor(to.z);

        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);

        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY
                : ((stepX > 0 ? (x + 1.0 - from.x) : (from.x - x)) * tDeltaX);
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY
                : ((stepY > 0 ? (y + 1.0 - from.y) : (from.y - y)) * tDeltaY);
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY
                : ((stepZ > 0 ? (z + 1.0 - from.z) : (from.z - z)) * tDeltaZ);

        float dbL = 0f, dbM = 0f, dbH = 0f;
        int maxSteps = Math.min(768, (int) Math.ceil(dist * 2.5) + 4);
        boolean first = true;

        for (int s = 0; s < maxSteps; s++) {
            boolean isEnd = (x == endX && y == endY && z == endZ);
            if (hitUnloadedOut != null && !world.isChunkLoaded(x, z)) {
                hitUnloadedOut[0] = true;
            }
            if (!(first && skipStartBlock) && !isEnd && world.isInBounds(x, y, z)) {
                float cov = world.rayTransmissionCoverage(x, y, z, from, to);
                if (cov > 0.01f) {
                    if (firstHitOut != null && firstHitOut[0] == Integer.MIN_VALUE) {
                        firstHitOut[0] = x;
                        firstHitOut[1] = y;
                        firstHitOut[2] = z;
                    }
                    Material m = world.materialAt(x, y, z);
                    dbL += m.transmissionDbLow() * cov;
                    dbM += m.transmissionDbMid() * cov;
                    dbH += m.transmissionDbHigh() * cov;
                    if (dbL >= 72f && dbM >= 72f && dbH >= 72f) {
                        break;
                    }
                }
            }
            first = false;
            if (isEnd) break;
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                if (tMaxX > 1.0) break;
                x += stepX;
                tMaxX += tDeltaX;
            } else if (tMaxY <= tMaxZ) {
                if (tMaxY > 1.0) break;
                y += stepY;
                tMaxY += tDeltaY;
            } else {
                if (tMaxZ > 1.0) break;
                z += stepZ;
                tMaxZ += tDeltaZ;
            }
        }
        return new float[] {Math.min(72f, dbL), Math.min(72f, dbM), Math.min(72f, dbH)};
    }

    /** 3D Amanatides-Woo DDA raycast returning hit distance, face normal, and acoustic material. */
    private static RayHit castRay(VoxelWorld world, float ox, float oy, float oz,
                                  float dx, float dy, float dz, float maxDist) {
        int x = Mth.floor(ox);
        int y = Mth.floor(oy);
        int z = Mth.floor(oz);

        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        float tDeltaX = stepX == 0 ? Float.POSITIVE_INFINITY : Math.abs(1.0f / dx);
        float tDeltaY = stepY == 0 ? Float.POSITIVE_INFINITY : Math.abs(1.0f / dy);
        float tDeltaZ = stepZ == 0 ? Float.POSITIVE_INFINITY : Math.abs(1.0f / dz);

        float tMaxX = stepX == 0 ? Float.POSITIVE_INFINITY
                : ((stepX > 0 ? (x + 1.0f - ox) : (ox - x)) * tDeltaX);
        float tMaxY = stepY == 0 ? Float.POSITIVE_INFINITY
                : ((stepY > 0 ? (y + 1.0f - oy) : (oy - y)) * tDeltaY);
        float tMaxZ = stepZ == 0 ? Float.POSITIVE_INFINITY
                : ((stepZ > 0 ? (z + 1.0f - oz) : (oz - z)) * tDeltaZ);

        int nx = 0, ny = 0, nz = 0;
        float t = 0f;
        int maxSteps = (int) (maxDist * 1.8f) + 4;

        for (int s = 0; s < maxSteps; s++) {
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                t = tMaxX;
                x += stepX;
                tMaxX += tDeltaX;
                nx = -stepX; ny = 0; nz = 0;
            } else if (tMaxY <= tMaxZ) {
                t = tMaxY;
                y += stepY;
                tMaxY += tDeltaY;
                nx = 0; ny = -stepY; nz = 0;
            } else {
                t = tMaxZ;
                z += stepZ;
                tMaxZ += tDeltaZ;
                nx = 0; ny = 0; nz = -stepZ;
            }
            if (t > maxDist || !world.isInBounds(x, y, z)) {
                return RayHit.MISS;
            }
            if (world.isOpaque(x, y, z)) {
                return new RayHit(true, t, x, y, z, nx, ny, nz, world.materialAt(x, y, z));
            }
        }
        return RayHit.MISS;
    }

    private static int nearestBin(float dx, float dy, float dz) {
        int best = 0;
        float bestDot = -2f;
        for (int i = 0; i < MAX_EARLY_TAPS; i++) {
            float dot = dx * BIN_X[i] + dy * BIN_Y[i] + dz * BIN_Z[i];
            if (dot > bestDot) {
                bestDot = dot;
                best = i;
            }
        }
        return best;
    }

    static float dbToGain(float db) {
        if (db <= -72f) return 0f;
        if (db >= 0f) return 1f;
        return (float) Math.pow(10.0, db / 20.0);
    }
}
