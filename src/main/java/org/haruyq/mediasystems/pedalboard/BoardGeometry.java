package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.jetbrains.annotations.Nullable;

/**
 * Pure 2D/3D coordinate transforms, tilted surface raycasting, slat gap checks,
 * and Separating Axis Theorem (SAT) OBB collision + jack plug clearance math for pedalboards.
 */
public final class BoardGeometry {
    /** Fine placement snap increment on the board surface (0.25 px = 1/64 block). */
    public static final float GRID_STEP = 0.25f;
    /** Deck thickness of slatted rails (in 1/16 blocks). */
    public static final float SLAT_THICKNESS = 0.35f;
    /** Flat case floor deck height (in 1/16 blocks). */
    public static final float CASE_DECK_Y = 0.95f;
    /** Usable deck margin from outer edges (in 1/16 blocks). */
    public static final float EDGE_MARGIN = 0.55f;

    public enum PlacementStatus {
        OK,
        OUT_OF_BOUNDS,
        OVERLAPS_PEDAL,
        BLOCKS_JACK_PLUG,
        NEEDS_SLATTED_BOARD,
        NO_UNDER_CLEARANCE
    }

    public record PlacementCheck(PlacementStatus status, MountLayer resolvedLayer, int riserUnitId) {
        public boolean valid() {
            return status == PlacementStatus.OK;
        }
    }

    /** 2D Oriented Bounding Box in board (u, v) coordinates. */
    public record Obb2D(double cx, double cz, double halfW, double halfD, double cos, double sin) {
        public static Obb2D of(double cx, double cz, double width, double depth, double yawDeg) {
            double rad = Math.toRadians(yawDeg);
            return new Obb2D(cx, cz, width * 0.5, depth * 0.5, Math.cos(rad), Math.sin(rad));
        }

        public double[][] corners() {
            double ux = cos * halfW, uz = sin * halfW;
            double vx = -sin * halfD, vz = cos * halfD;
            return new double[][]{
                    {cx - ux - vx, cz - uz - vz},
                    {cx + ux - vx, cz + uz - vz},
                    {cx + ux + vx, cz + uz + vz},
                    {cx - ux + vx, cz - uz + vz}
            };
        }

        public boolean inside(double minU, double maxU, double minV, double maxV) {
            for (double[] c : corners()) {
                if (c[0] < minU - 1e-4 || c[0] > maxU + 1e-4 || c[1] < minV - 1e-4 || c[1] > maxV + 1e-4) {
                    return false;
                }
            }
            return true;
        }

        public boolean containsPoint(double u, double v) {
            double dx = u - cx, dz = v - cz;
            double localX = dx * cos + dz * sin;
            double localZ = -dx * sin + dz * cos;
            return Math.abs(localX) <= halfW + 1e-4 && Math.abs(localZ) <= halfD + 1e-4;
        }

        public boolean intersects(Obb2D other) {
            double[][] a = corners();
            double[][] b = other.corners();
            return overlapsOnAxis(a, b, cos, sin)
                    && overlapsOnAxis(a, b, -sin, cos)
                    && overlapsOnAxis(a, b, other.cos, other.sin)
                    && overlapsOnAxis(a, b, -other.sin, other.cos);
        }

        private static boolean overlapsOnAxis(double[][] a, double[][] b, double ax, double az) {
            double aMin = Double.POSITIVE_INFINITY, aMax = Double.NEGATIVE_INFINITY;
            for (double[] p : a) {
                double proj = p[0] * ax + p[1] * az;
                if (proj < aMin) aMin = proj;
                if (proj > aMax) aMax = proj;
            }
            double bMin = Double.POSITIVE_INFINITY, bMax = Double.NEGATIVE_INFINITY;
            for (double[] p : b) {
                double proj = p[0] * ax + p[1] * az;
                if (proj < bMin) bMin = proj;
                if (proj > bMax) bMax = proj;
            }
            return aMax > bMin + 0.04 && bMax > aMin + 0.04;
        }
    }

    private BoardGeometry() {
    }

    public static float snap(float value) {
        return Math.round(value / GRID_STEP) * GRID_STEP;
    }

    public static float normalizeYaw(float deg) {
        float mod = deg % 360f;
        return mod < 0 ? mod + 360f : mod;
    }

    /** Top deck surface Y (in 1/16 blocks) at coordinate {@code v} ∈ [0, depthPx]. */
    public static float deckY(BoardSize size, BoardSize.Finish finish, float v) {
        if (!finish.slatted) return CASE_DECK_Y;
        float t = MsMath.clamp(v / size.depthPx(), 0f, 1f);
        return size.slattedBackY + (size.slattedFrontY - size.slattedBackY) * t;
    }

    /** Forward slope tilt angle in degrees (positive = back edge higher than front edge). */
    public static float tiltDegrees(BoardSize size, BoardSize.Finish finish) {
        if (!finish.slatted) return 0f;
        return (float) Math.toDegrees(Math.atan2(size.slattedBackY - size.slattedFrontY, size.depthPx()));
    }

    /** Vertical underside clearance available under the slats at coordinate {@code v}. */
    public static float undersideClearance(BoardSize size, BoardSize.Finish finish, float v) {
        if (!finish.slatted) return 0f;
        return Math.max(0f, deckY(size, finish, v) - SLAT_THICKNESS);
    }

    /** Returns true if coordinate {@code v} falls in an open slat gap on a slatted board. */
    public static boolean isInSlatGap(BoardSize size, BoardSize.Finish finish, float v) {
        if (!finish.slatted) return false;
        float usableStart = EDGE_MARGIN + 0.35f;
        float usableEnd = size.depthPx() - EDGE_MARGIN - 0.35f;
        if (v < usableStart || v > usableEnd) return false;
        int slats = size.slatCount;
        float span = usableEnd - usableStart;
        float pitch = span / slats;
        float railWidth = pitch * 0.58f;
        float local = (v - usableStart) % pitch;
        return local > railWidth;
    }

    /** Computes the OBB of a pedal placed at (u, v, yawDeg) at board scale. */
    public static Obb2D pedalObb(PedalSpec spec, float u, float v, float yawDeg) {
        return Obb2D.of(u, v, spec.width * PedalSpec.BOARD_SCALE, spec.depth * PedalSpec.BOARD_SCALE, yawDeg);
    }

    /** Computes the 2D OBB occupied by a plugged connector protruding from a mounted pedal's jack. */
    public static Obb2D jackPlugObb(PedalSpec spec, float u, float v, float yawDeg, PedalSpec.JackSpec jack) {
        float scale = PedalSpec.BOARD_SCALE;
        double rad = Math.toRadians(yawDeg);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double jx = (jack.x() - spec.centerX()) * scale;
        double jz = (jack.z() - spec.centerZ()) * scale;
        double dx = jack.dirX();
        double dz = jack.dirZ();
        double len = jack.clearance() * scale;
        // Center of the plug body sits half a clearance length outward along the jack direction.
        double cxLocal = jx + dx * (len * 0.5);
        double czLocal = jz + dz * (len * 0.5);
        double worldU = u + cxLocal * cos - czLocal * sin;
        double worldV = v + cxLocal * sin + czLocal * cos;
        double plugWidth = jack.kind().isDc() ? 0.55 : 0.90;
        double dirAngle = Math.toDegrees(Math.atan2(dz, dx)) + yawDeg;
        return Obb2D.of(worldU, worldV, len, plugWidth, dirAngle);
    }

    /** Validates placing {@code spec} on a board with full OBB + riser + underside + plugged-jack checks. */
    public static PlacementCheck validatePlacement(BoardSize size, BoardSize.Finish finish,
                                                   List<MountedPedal> existing, List<BoardCable> cables,
                                                   PedalSpec spec, float u, float v, float yawDeg,
                                                   boolean requestUnder) {
        Obb2D candidate = pedalObb(spec, u, v, yawDeg);
        if (!candidate.inside(EDGE_MARGIN, size.widthPx() - EDGE_MARGIN, EDGE_MARGIN, size.depthPx() - EDGE_MARGIN)) {
            return new PlacementCheck(PlacementStatus.OUT_OF_BOUNDS, MountLayer.TOP, -1);
        }

        if (requestUnder) {
            if (!finish.slatted || !spec.underMountable) {
                return new PlacementCheck(PlacementStatus.NEEDS_SLATTED_BOARD, MountLayer.UNDER, -1);
            }
            float needed = spec.height * PedalSpec.BOARD_SCALE + 0.15f;
            for (double[] corner : candidate.corners()) {
                if (undersideClearance(size, finish, (float) corner[1]) < needed) {
                    return new PlacementCheck(PlacementStatus.NO_UNDER_CLEARANCE, MountLayer.UNDER, -1);
                }
            }
            for (MountedPedal other : existing) {
                if (other.layer() != MountLayer.UNDER) continue;
                PedalSpec otherSpec = PedalRegistry.get(other.state().pedalId());
                if (otherSpec != null && candidate.intersects(pedalObb(otherSpec, other.u(), other.v(), other.yawDeg()))) {
                    return new PlacementCheck(PlacementStatus.OVERLAPS_PEDAL, MountLayer.UNDER, -1);
                }
            }
            return new PlacementCheck(PlacementStatus.OK, MountLayer.UNDER, -1);
        }

        // Check if placing an effect/utility squarely on top of an existing riser.
        MountLayer layer = MountLayer.TOP;
        int riserId = -1;
        if (!spec.isRiser) {
            for (MountedPedal other : existing) {
                if (other.layer() != MountLayer.TOP) continue;
                PedalSpec otherSpec = PedalRegistry.get(other.state().pedalId());
                if (otherSpec != null && otherSpec.isRiser) {
                    Obb2D riserObb = pedalObb(otherSpec, other.u(), other.v(), other.yawDeg());
                    if (riserObb.containsPoint(u, v)) {
                        layer = MountLayer.ON_RISER;
                        riserId = other.unitId();
                        break;
                    }
                }
            }
        }

        for (MountedPedal other : existing) {
            if (other.layer() == MountLayer.UNDER) continue;
            if (layer == MountLayer.ON_RISER && other.unitId() == riserId) continue;
            PedalSpec otherSpec = PedalRegistry.get(other.state().pedalId());
            if (otherSpec == null) continue;
            // Allow a pedal on a riser only to collide with other pedals on the same height or non-riser TOP units.
            if (layer == MountLayer.ON_RISER && other.layer() == MountLayer.TOP && otherSpec.isRiser) continue;
            if (candidate.intersects(pedalObb(otherSpec, other.u(), other.v(), other.yawDeg()))) {
                return new PlacementCheck(PlacementStatus.OVERLAPS_PEDAL, layer, riserId);
            }
            // Check collision against any currently plugged jack on that neighboring pedal!
            for (PedalSpec.JackSpec jack : otherSpec.jacks) {
                boolean occupied = cables.stream().anyMatch(c -> c.touches(other.unitId(), jack.name()));
                if (occupied && candidate.intersects(jackPlugObb(otherSpec, other.u(), other.v(), other.yawDeg(), jack))) {
                    return new PlacementCheck(PlacementStatus.BLOCKS_JACK_PLUG, layer, riserId);
                }
            }
        }
        return new PlacementCheck(PlacementStatus.OK, layer, riserId);
    }

    /** Checks whether a plug inserted into {@code target}'s {@code jack} fits without colliding with neighboring pedals. */
    public static boolean hasJackClearance(BoardSize size, BoardSize.Finish finish,
                                           List<MountedPedal> pedals, MountedPedal target, PedalSpec.JackSpec jack) {
        PedalSpec targetSpec = PedalRegistry.get(target.state().pedalId());
        if (targetSpec == null) return false;
        Obb2D plug = jackPlugObb(targetSpec, target.u(), target.v(), target.yawDeg(), jack);
        for (MountedPedal other : pedals) {
            if (other.unitId() == target.unitId()) continue;
            if (other.layer() != target.layer()) continue;
            PedalSpec otherSpec = PedalRegistry.get(other.state().pedalId());
            if (otherSpec != null && plug.intersects(pedalObb(otherSpec, other.u(), other.v(), other.yawDeg()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Converts board-local 1/16-block coords (u, yPx, v) into world-space coordinates relative to root block {@code rootPos}.
     */
    public static Vec3 boardToWorld(BlockPos rootPos, Direction facing, BoardSize size, float u, float yPx, float v) {
        Direction right = facing.getCounterClockWise();
        double dx = (u - 8.0) / 16.0;
        double dz = (v - (size.depthPx() - 8.0)) / 16.0;
        return new Vec3(
                rootPos.getX() + 0.5 + dx * right.getStepX() + dz * facing.getStepX(),
                rootPos.getY() + yPx / 16.0,
                rootPos.getZ() + 0.5 + dx * right.getStepZ() + dz * facing.getStepZ());
    }

    /**
     * Inverse of {@link #boardToWorld}: converts a world-space point into board-local 1/16-block coords (u, yPx, v).
     */
    public static Vec3 worldToBoard(BlockPos rootPos, Direction facing, BoardSize size, Vec3 worldPoint) {
        Direction right = facing.getCounterClockWise();
        double rx = worldPoint.x - (rootPos.getX() + 0.5);
        double ry = worldPoint.y - rootPos.getY();
        double rz = worldPoint.z - (rootPos.getZ() + 0.5);
        double alongRight = rx * right.getStepX() + rz * right.getStepZ();
        double alongFront = rx * facing.getStepX() + rz * facing.getStepZ();
        return new Vec3(
                alongRight * 16.0 + 8.0,
                ry * 16.0,
                alongFront * 16.0 + (size.depthPx() - 8.0));
    }

    /** Transforms a 1.0x local pedal coordinate (0..16) of a mounted pedal into board-local (u, yPx, v) coordinates. */
    public static Vec3 pedalLocalToBoard(BoardSize size, BoardSize.Finish finish, List<MountedPedal> allPedals,
                                         MountedPedal pedal, Vec3 local16) {
        PedalSpec spec = PedalRegistry.get(pedal.state().pedalId());
        if (spec == null) return new Vec3(pedal.u(), deckY(size, finish, pedal.v()), pedal.v());
        float scale = PedalSpec.BOARD_SCALE;
        double lx = (local16.x - spec.centerX()) * scale;
        double ly = local16.y * scale;
        double lz = (local16.z - spec.centerZ()) * scale;
        double rad = Math.toRadians(pedal.yawDeg());
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double rx = lx * cos - lz * sin;
        double rz = lx * sin + lz * cos;

        double tiltRad = Math.toRadians(tiltDegrees(size, finish));
        double cosT = Math.cos(tiltRad), sinT = Math.sin(tiltRad);
        double baseY = mountBaseY(size, finish, allPedals, pedal, spec);

        // Rotate in (y, v) plane by board tilt around the pedal base center.
        double tiltedV = pedal.v() + rz * cosT + ly * sinT;
        double tiltedY = baseY + ly * cosT - rz * sinT;
        return new Vec3(pedal.u() + rx, tiltedY, tiltedV);
    }

    /** Transforms a board-local (u, yPx, v) point back into a mounted pedal's 1.0x local coordinate space (0..16). */
    public static Vec3 boardToPedalLocal(BoardSize size, BoardSize.Finish finish, List<MountedPedal> allPedals,
                                         MountedPedal pedal, Vec3 boardPt) {
        PedalSpec spec = PedalRegistry.get(pedal.state().pedalId());
        if (spec == null) return Vec3.ZERO;
        float scale = PedalSpec.BOARD_SCALE;
        double baseY = mountBaseY(size, finish, allPedals, pedal, spec);
        double tiltRad = Math.toRadians(tiltDegrees(size, finish));
        double cosT = Math.cos(tiltRad), sinT = Math.sin(tiltRad);
        double du = boardPt.x - pedal.u();
        double dy = boardPt.y - baseY;
        double dv = boardPt.z - pedal.v();

        // Undo board tilt in (y, v) plane.
        double untiltZ = dv * cosT - dy * sinT;
        double untiltY = dy * cosT + dv * sinT;

        // Undo pedal yaw in (u, z) plane.
        double rad = Math.toRadians(pedal.yawDeg());
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double lx = du * cos + untiltZ * sin;
        double lz = -du * sin + untiltZ * cos;

        return new Vec3(lx / scale + spec.centerX(), untiltY / scale, lz / scale + spec.centerZ());
    }

    /** Base Y (in 1/16 blocks) where the bottom of {@code pedal} rests on the board. */
    public static float mountBaseY(BoardSize size, BoardSize.Finish finish, List<MountedPedal> allPedals,
                                   MountedPedal pedal, PedalSpec spec) {
        float y = deckY(size, finish, pedal.v());
        if (pedal.layer() == MountLayer.UNDER) {
            return y - SLAT_THICKNESS - spec.height * PedalSpec.BOARD_SCALE;
        }
        if (pedal.layer() == MountLayer.ON_RISER) {
            for (MountedPedal other : allPedals) {
                if (other.unitId() == pedal.riserUnitId()) {
                    PedalSpec riserSpec = PedalRegistry.get(other.state().pedalId());
                    if (riserSpec != null) {
                        return y + riserSpec.height * PedalSpec.BOARD_SCALE;
                    }
                }
            }
        }
        return y;
    }

    /** Intersects a ray (in block-space) with the board's tilted deck plane; returns board-local (u, yPx, v) or null. */
    @Nullable
    public static Vec3 raycastDeck(BlockPos rootPos, Direction facing, BoardSize size, BoardSize.Finish finish,
                                   Vec3 eyeWorld, Vec3 dirWorld, float extraYOffset) {
        Vec3 p0 = worldToBoard(rootPos, facing, size, eyeWorld);
        Vec3 p1 = worldToBoard(rootPos, facing, size, eyeWorld.add(dirWorld));
        Vec3 d = p1.subtract(p0);
        // Plane equation: y = y0 + slope * v, where y0 = backY + extraYOffset, slope = (frontY - backY) / depthPx.
        double y0 = (finish.slatted ? size.slattedBackY : CASE_DECK_Y) + extraYOffset;
        double slope = finish.slatted ? (size.slattedFrontY - size.slattedBackY) / (double) size.depthPx() : 0.0;
        double denom = d.y - slope * d.z;
        if (Math.abs(denom) < 1e-6) return null;
        double t = (y0 + slope * p0.z - p0.y) / denom;
        if (t < 0 || t > 10.0) return null;
        return p0.add(d.scale(t));
    }

    /** Computes the world-space position of a jack on a mounted pedal. */
    public static Vec3 mountedJackWorld(BlockPos rootPos, Direction facing, BoardSize size, BoardSize.Finish finish,
                                        List<MountedPedal> allPedals, MountedPedal pedal, PedalSpec.JackSpec jack) {
        Vec3 boardPt = pedalLocalToBoard(size, finish, allPedals, pedal, jack.position());
        return boardToWorld(rootPos, facing, size, (float) boardPt.x, (float) boardPt.y, (float) boardPt.z);
    }

    /** Computes the world-space unit direction of a jack on a mounted pedal. */
    public static Vec3 mountedJackWorldDir(BlockPos rootPos, Direction facing, BoardSize size, BoardSize.Finish finish,
                                           List<MountedPedal> allPedals, MountedPedal pedal, PedalSpec.JackSpec jack) {
        Vec3 a = pedalLocalToBoard(size, finish, allPedals, pedal, jack.position());
        Vec3 b = pedalLocalToBoard(size, finish, allPedals, pedal, jack.position().add(jack.direction()));
        Vec3 wa = boardToWorld(rootPos, facing, size, (float) a.x, (float) a.y, (float) a.z);
        Vec3 wb = boardToWorld(rootPos, facing, size, (float) b.x, (float) b.y, (float) b.z);
        return wb.subtract(wa).normalize();
    }
}
