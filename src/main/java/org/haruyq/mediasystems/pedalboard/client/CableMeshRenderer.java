package org.haruyq.mediasystems.pedalboard.client;

import org.haruyq.mediasystems.platform.MsLists;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.client.mesh.Mesh;
import org.haruyq.mediasystems.pedalboard.BoardGeometry;
import org.haruyq.mediasystems.pedalboard.BoardSize;
import org.haruyq.mediasystems.pedalboard.CableColor;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.Waypoint;

/**
 * Volumetric continuous 3D cable and plug renderer:
 * - Low-profile pancake / 90° L-shaped 1/4" plugs & sleek DC barrel plugs
 * - Continuous 6-sided parallel-transport swept tubes (zero gaps, twists, or stair-step seams)
 * - Smooth cubic Bézier & centripetal Catmull-Rom board routing (top, waypoints, under-slat dives)
 * - Floor-draping external cables (up to 15m) with dynamic tension & Tweed braid striping
 * - Floor-resting Waiting Shield Plugs
 */
public final class CableMeshRenderer {
    private static final float UNIT = 1f / 16f;
    private static final int CHROME = 0xD2D6DC;
    private static final int NICKEL = 0x9FA5AE;
    private static final int BOOT = 0x1A1B20;
    private static final int GOLD = 0xD6B056;

    private static final int SIDES = 6;
    private static final double[] COS6 = new double[SIDES];
    private static final double[] SIN6 = new double[SIDES];

    static {
        for (int i = 0; i < SIDES; i++) {
            double a = i * (Math.PI * 2.0 / SIDES);
            COS6[i] = Math.cos(a);
            SIN6[i] = Math.sin(a);
        }
    }

    private record PlugExit(Vec3 tip, Vec3 exitDir) {
    }

    private CableMeshRenderer() {
    }

    /** Renders a world-scale plugged connector (1/4" phone plug or DC barrel) exiting {@code jackPos} along {@code dir}. */
    public static Vec3 drawPlug(PoseStack pose, VertexConsumer out, Vec3 jackPos, Vec3 dir,
                                boolean isDc, float scale, int light) {
        Vec3 forward = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        if (isDc) {
            float collar = Math.max(0.006f, 0.011f * scale);
            float barrel = Math.max(0.022f, 0.040f * scale);
            float r = Math.max(0.0072f, 0.0115f * scale);
            Vec3 p1 = jackPos.add(forward.scale(collar));
            Vec3 p2 = jackPos.add(forward.scale(barrel));
            drawCylinder(pose, out, jackPos, p1, r * 0.82f, NICKEL, light);
            drawCylinder(pose, out, p1, p2, r, BOOT, light);
            return p2;
        }
        // Realistic 1/4" straight TS plug: nickel collar -> chrome knurled barrel -> black strain-relief boot.
        // Minimum radii guarantee the boot is always visibly wider than the 0.0076 shield cable jacket!
        float neckLen = Math.max(0.008f, 0.016f * scale);
        float headLen = Math.max(0.024f, 0.044f * scale);
        float bootLen = Math.max(0.014f, 0.024f * scale);
        float r = Math.max(0.0125f, 0.021f * scale);
        float bootR = Math.max(0.0098f, r * 0.78f);
        Vec3 p1 = jackPos.add(forward.scale(neckLen));
        Vec3 p2 = p1.add(forward.scale(headLen));
        Vec3 p3 = p2.add(forward.scale(bootLen));
        drawCylinder(pose, out, jackPos, p1, r * 0.68f, NICKEL, light);
        drawCylinder(pose, out, p1, p2, r, CHROME, light);
        drawCylinder(pose, out, p2, p3, bootR, BOOT, light);
        return p3;
    }

    /**
     * Renders a sleek low-profile pancake / right-angle L-plug for internal board cabling and returns
     * the exact tip position + exit direction where the cable jacket begins (zero overlap with boot!).
     */
    private static PlugExit drawBoardPlug(PoseStack pose, VertexConsumer out, Vec3 jackPos, Vec3 dir,
                                          Vec3 aimTarget, boolean isDc, float scale, int light) {
        Vec3 forward = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        if (isDc) {
            float collar = Math.max(0.005f, 0.010f * scale);
            float barrel = Math.max(0.020f, 0.040f * scale);
            float r = Math.max(0.0066f, 0.011f * scale);
            Vec3 p1 = jackPos.add(forward.scale(collar));
            Vec3 p2 = jackPos.add(forward.scale(barrel));
            drawCylinder(pose, out, jackPos, p1, r * 0.82f, NICKEL, light);
            drawCylinder(pose, out, p1, p2, r, BOOT, light);
            return new PlugExit(p2.subtract(forward.scale(0.002)), forward);
        }

        float collarLen = Math.max(0.007f, 0.013f * scale);
        float headLen = Math.max(0.014f, 0.024f * scale);
        float bootLen = Math.max(0.010f, 0.018f * scale);
        float r = Math.max(0.0110f, 0.020f * scale);
        float bootR = Math.max(0.0086f, r * 0.76f);
        Vec3 p1 = jackPos.add(forward.scale(collarLen));
        Vec3 p2 = p1.add(forward.scale(headLen));
        drawCylinder(pose, out, jackPos, p1, r * 0.68f, NICKEL, light);
        drawCylinder(pose, out, p1, p2, r * 1.02f, CHROME, light);

        // If the cable goes mostly sideways/backwards relative to the jack normal, use a clean 90° L-turn boot!
        Vec3 toTarget = aimTarget.subtract(jackPos);
        double dist = toTarget.length();
        Vec3 perp = toTarget.subtract(forward.scale(toTarget.dot(forward)));
        if (dist > 0.03 && toTarget.dot(forward) < dist * 0.30 && perp.lengthSqr() > 1e-5) {
            Vec3 turnDir = perp.normalize();
            Vec3 headCenter = p1.lerp(p2, 0.55);
            Vec3 tip = headCenter.add(turnDir.scale(r * 0.85f + bootLen));
            drawCylinder(pose, out, headCenter, tip, bootR, BOOT, light);
            return new PlugExit(tip.subtract(turnDir.scale(0.002)), turnDir);
        }

        // Otherwise compact straight pancake boot (embedded 2mm so cable emerges cleanly from boot center!)
        Vec3 tip = p2.add(forward.scale(bootLen));
        drawCylinder(pose, out, p2, tip, bootR, BOOT, light);
        return new PlugExit(tip.subtract(forward.scale(0.002)), forward);
    }

    /** Renders an unplugged gleaming 1/4" straight phone plug resting on the floor (Waiting Shield state). */
    public static void drawWaitingFloorPlug(PoseStack pose, VertexConsumer out, Vec3 restPos, Vec3 approachDir,
                                            CableColor color, int light) {
        Vec3 dir = new Vec3(approachDir.x, 0, approachDir.z);
        dir = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(1, 0, 0);
        Vec3 p0 = restPos.add(0, 0.018, 0);
        Vec3 pBoot = p0.add(dir.scale(0.036));
        Vec3 pBarrel = pBoot.add(dir.scale(0.090));
        Vec3 pSleeve = pBarrel.add(dir.scale(0.056));
        Vec3 pRing = pSleeve.add(dir.scale(0.010));
        Vec3 pTip = pRing.add(dir.scale(0.024));

        drawCylinder(pose, out, p0, pBoot, 0.0115f, BOOT, light);
        drawCylinder(pose, out, pBoot, pBarrel, 0.0155f, color == CableColor.TWEED ? GOLD : CHROME, light);
        drawCylinder(pose, out, pBarrel, pSleeve, 0.0085f, CHROME, light);
        drawCylinder(pose, out, pSleeve, pRing, 0.0085f, 0x101114, light);
        drawCylinder(pose, out, pRing, pTip, 0.0092f, GOLD, light);
    }

    /** Draws all internal patch & DC cables on a live PedalboardBlockEntity. */
    public static void drawBoardCables(PoseStack pose, VertexConsumer out, PedalboardBlockEntity board, int light) {
        drawBoardCables(pose, out, board.size(), board.finish(), board.pedals(), board.cables(), light);
    }

    /** Draws all internal patch & DC cables in board-local block coordinates (used by both BER and 3D item renderer). */
    public static void drawBoardCables(PoseStack pose, VertexConsumer out, BoardSize size, BoardSize.Finish finish,
                                       List<MountedPedal> pedals, List<BoardCable> cables, int light) {
        for (BoardCable cable : cables) {
            MountedPedal from = findPedal(pedals, cable.fromUnit());
            MountedPedal to = findPedal(pedals, cable.toUnit());
            if (from == null || to == null) continue;
            PedalSpec specA = PedalRegistry.get(from.state().pedalId());
            PedalSpec specB = PedalRegistry.get(to.state().pedalId());
            if (specA == null || specB == null) continue;
            PedalSpec.JackSpec ja = specA.jack(cable.fromJack());
            PedalSpec.JackSpec jb = specB.jack(cable.toJack());
            if (ja == null || jb == null) continue;

            boolean isDc = cable.kind() == CableKind.DC;
            Vec3 aBoard = BoardGeometry.pedalLocalToBoard(size, finish, pedals, from, ja.position());
            Vec3 aDir = BoardGeometry.pedalLocalToBoard(size, finish, pedals, from, ja.position().add(ja.direction()))
                    .subtract(aBoard).normalize();
            Vec3 bBoard = BoardGeometry.pedalLocalToBoard(size, finish, pedals, to, jb.position());
            Vec3 bDir = BoardGeometry.pedalLocalToBoard(size, finish, pedals, to, jb.position().add(jb.direction()))
                    .subtract(bBoard).normalize();

            Vec3 aPos = aBoard.scale(UNIT);
            Vec3 bPos = bBoard.scale(UNIT);

            // Determine initial/final aim target so 90° L-plugs turn cleanly toward the cable path!
            Vec3 firstAim = bPos;
            Vec3 lastAim = aPos;
            if (!cable.waypoints().isEmpty()) {
                firstAim = waypointPos(size, finish, cable.waypoints().get(0));
                lastAim = waypointPos(size, finish, MsLists.last(cable.waypoints()));
            }

            PlugExit exitA = drawBoardPlug(pose, out, aPos, aDir, firstAim, isDc, PedalSpec.BOARD_SCALE, light);
            PlugExit exitB = drawBoardPlug(pose, out, bPos, bDir, lastAim, isDc, PedalSpec.BOARD_SCALE, light);

            float radius = isDc ? 0.0048f : 0.0072f;
            boolean startUnder = from.layer() == MountLayer.UNDER;
            boolean endUnder = to.layer() == MountLayer.UNDER;

            // Case 1: Clean direct connection (no manual waypoints, neither under-mounted) -> smooth cubic Bézier!
            if (cable.waypoints().isEmpty() && !startUnder && !endUnder) {
                double gap = exitA.tip.distanceTo(exitB.tip);
                if (gap <= 0.018) {
                    drawContinuousTube(pose, out, List.of(exitA.tip, exitB.tip), radius, cable.color(), light);
                } else {
                    double handle = Math.min(gap * 0.36, 0.085);
                    Vec3 c0 = exitA.tip.add(exitA.exitDir.scale(handle));
                    Vec3 c1 = exitB.tip.add(exitB.exitDir.scale(handle));
                    int steps = MsMath.clamp((int) Math.ceil(gap * 42.0), 6, 18);
                    List<Vec3> pts = new ArrayList<>(steps + 1);
                    for (int i = 0; i <= steps; i++) {
                        double t = i / (double) steps;
                        Vec3 pt = cubicBezier(exitA.tip, c0, c1, exitB.tip, t);
                        if (i > 0 && i < steps) {
                            float deckMin = BoardGeometry.deckY(size, finish, (float) (pt.z / UNIT)) * UNIT + radius + 0.002f;
                            if (pt.y < deckMin) pt = new Vec3(pt.x, deckMin, pt.z);
                        }
                        pts.add(pt);
                    }
                    drawContinuousTube(pose, out, pts, radius, cable.color(), light);
                }
                continue;
            }

            // Case 2: Under-mounted PSU drop OR manual board waypoints / under-slat dives!
            List<Vec3> control = new ArrayList<>();
            control.add(exitA.tip);
            if ((startUnder || endUnder) && cable.waypoints().isEmpty() && finish.slatted) {
                float vMid = (float) ((aBoard.z + bBoard.z) * 0.5);
                float underY = Math.max(0.28f, BoardGeometry.deckY(size, finish, vMid) - BoardGeometry.SLAT_THICKNESS - 0.35f) * UNIT;
                Vec3 dropA = new Vec3(exitA.tip.x, Math.min(exitA.tip.y, underY), exitA.tip.z);
                Vec3 dropB = new Vec3(exitB.tip.x, Math.min(exitB.tip.y, underY), exitB.tip.z);
                control.add(dropA);
                control.add(dropB);
            } else {
                Vec3 firstWp = waypointPos(size, finish, cable.waypoints().get(0));
                double stubA = Math.min(0.022, exitA.tip.distanceTo(firstWp) * 0.25);
                if (stubA > 0.005) control.add(exitA.tip.add(exitA.exitDir.scale(stubA)));

                for (Waypoint wp : cable.waypoints()) {
                    control.add(waypointPos(size, finish, wp));
                }

                Vec3 lastWp = waypointPos(size, finish, MsLists.last(cable.waypoints()));
                double stubB = Math.min(0.022, exitB.tip.distanceTo(lastWp) * 0.25);
                if (stubB > 0.005) control.add(exitB.tip.add(exitB.exitDir.scale(stubB)));
            }
            control.add(exitB.tip);
            drawSmoothPolyline(pose, out, control, radius, cable.color(), light, 5);
        }
    }

    private static Vec3 waypointPos(BoardSize size, BoardSize.Finish finish, Waypoint wp) {
        float y = wp.underBoard() && finish.slatted
                ? Math.max(0.28f, BoardGeometry.deckY(size, finish, wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                : BoardGeometry.deckY(size, finish, wp.v()) + 0.18f;
        return new Vec3(wp.u() * UNIT, y * UNIT, wp.v() * UNIT);
    }

    private static MountedPedal findPedal(List<MountedPedal> pedals, int unitId) {
        for (MountedPedal p : pedals) {
            if (p.unitId() == unitId) return p;
        }
        return null;
    }

    /**
     * Draws a realistic draping external cable between two world points:
     * - Embeds both ends cleanly inside each plug's black strain-relief boot with a coaxial exit stub
     * - Uses a zero-endpoint-slope sag envelope (16·t²·(1-t)²) so the cable NEVER kinks at the plug boot
     * - Smoothly drapes onto {@code floorY} and tightens dynamically as length approaches {@code maxLength}
     */
    public static void drawFloorDrapedCable(PoseStack pose, VertexConsumer out,
                                            Vec3 fromPos, Vec3 fromDir, Vec3 toPos, Vec3 toDir,
                                            float radius, CableColor color, double maxLength,
                                            double floorY, int light) {
        Vec3 fDir = fromDir.lengthSqr() > 1e-6 ? fromDir.normalize() : new Vec3(0, 0, 1);
        Vec3 tDir = toDir.lengthSqr() > 1e-6 ? toDir.normalize() : new Vec3(0, 0, 1);
        double dist = fromPos.distanceTo(toPos);

        // Seat start/end slightly inside each black rubber boot so there is never a visible seam or gap!
        Vec3 fromSeated = fromPos.subtract(fDir.scale(0.004));
        Vec3 toSeated = toPos.subtract(tDir.scale(0.004));

        if (dist < 0.03) {
            drawContinuousTube(pose, out, List.of(fromSeated, toSeated), radius, color, light);
            return;
        }

        // Coaxial exit stubs keep the first ring 100% aligned with the plug barrel & clear neighboring pedals/rails.
        double stubLen = Math.min(0.026, dist * 0.14);
        Vec3 fromExit = fromPos.add(fDir.scale(stubLen));
        Vec3 toExit = toPos.add(tDir.scale(stubLen));
        double span = fromExit.distanceTo(toExit);

        double slackRatio = MsMath.clamp(1.0 - dist / Math.max(1.0, maxLength), 0.0, 1.0);
        double sag = Math.min(0.82, (0.08 + span * 0.10) * Math.pow(slackRatio, 0.75));
        if (span < 0.35) {
            sag *= span / 0.35;
        }
        int segments = MsMath.clamp((int) Math.ceil(span * 7.0), 12, 52);

        double handle = Math.min(0.24, Math.max(0.04, span * 0.28));
        Vec3 c0 = fromExit.add(fDir.scale(handle));
        Vec3 c1 = toExit.add(tDir.scale(handle));
        double minY = floorY + radius + 0.004;

        List<Vec3> pts = new ArrayList<>(segments + 3);
        pts.add(fromSeated);
        for (int i = 0; i <= segments; i++) {
            double t = i / (double) segments;
            Vec3 b = cubicBezier(fromExit, c0, c1, toExit, t);
            // 16·t²·(1-t)² has ZERO derivative at t=0 and t=1, guaranteeing a smooth coaxial exit from both plugs!
            double u = 1.0 - t;
            double bell = 16.0 * t * t * u * u;
            double y = b.y - sag * bell;
            if (i > 1 && i < segments - 1 && y < minY) {
                y = minY;
            }
            pts.add(new Vec3(b.x, y, b.z));
        }
        pts.add(toSeated);
        drawContinuousTube(pose, out, pts, radius, color, light);
    }

    /** Draws a smooth centripetal Catmull-Rom continuous 3D tube (guaranteed loop-free on tight turns). */
    public static void drawSmoothPolyline(PoseStack pose, VertexConsumer out, List<Vec3> control,
                                          float radius, CableColor color, int light, int subSteps) {
        List<Vec3> clean = dedupe(control, 1e-4);
        if (clean.size() < 2) return;
        if (clean.size() == 2) {
            if (color == CableColor.TWEED) {
                Vec3 a = clean.get(0);
                Vec3 b = clean.get(1);
                int steps = MsMath.clamp((int) Math.ceil(a.distanceTo(b) * 24.0), 6, 24);
                List<Vec3> subdivided = new ArrayList<>(steps + 1);
                for (int i = 0; i <= steps; i++) {
                    subdivided.add(a.lerp(b, i / (double) steps));
                }
                drawContinuousTube(pose, out, subdivided, radius, color, light);
            } else {
                drawContinuousTube(pose, out, clean, radius, color, light);
            }
            return;
        }
        List<Vec3> pts = new ArrayList<>(clean.size() * subSteps + 1);
        pts.add(clean.get(0));
        for (int i = 0; i < clean.size() - 1; i++) {
            Vec3 p1 = clean.get(i);
            Vec3 p2 = clean.get(i + 1);
            // Extrapolate virtual endpoints cleanly so endpoints don't pinch.
            Vec3 p0 = i > 0 ? clean.get(i - 1) : p1.add(p1.subtract(p2));
            Vec3 p3 = i + 2 < clean.size() ? clean.get(i + 2) : p2.add(p2.subtract(p1));
            for (int s = 1; s <= subSteps; s++) {
                pts.add(centripetalCatmullRom(p0, p1, p2, p3, s / (double) subSteps));
            }
        }
        drawContinuousTube(pose, out, pts, radius, color, light);
    }

    private static Vec3 cubicBezier(Vec3 p0, Vec3 c0, Vec3 c1, Vec3 p3, double t) {
        double u = 1.0 - t;
        return p0.scale(u * u * u)
                .add(c0.scale(3.0 * u * u * t))
                .add(c1.scale(3.0 * u * t * t))
                .add(p3.scale(t * t * t));
    }

    /** Alpha = 0.5 centripetal Catmull-Rom spline (mathematically eliminates cusps and overshoots). */
    private static Vec3 centripetalCatmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double s) {
        double t0 = 0.0;
        double t1 = t0 + Math.sqrt(Math.max(1e-6, p0.distanceTo(p1)));
        double t2 = t1 + Math.sqrt(Math.max(1e-6, p1.distanceTo(p2)));
        double t3 = t2 + Math.sqrt(Math.max(1e-6, p2.distanceTo(p3)));
        double t = t1 + (t2 - t1) * s;

        Vec3 a1 = lerpRatio(p0, p1, t0, t1, t);
        Vec3 a2 = lerpRatio(p1, p2, t1, t2, t);
        Vec3 a3 = lerpRatio(p2, p3, t2, t3, t);
        Vec3 b1 = lerpRatio(a1, a2, t0, t2, t);
        Vec3 b2 = lerpRatio(a2, a3, t1, t3, t);
        return lerpRatio(b1, b2, t1, t2, t);
    }

    private static Vec3 lerpRatio(Vec3 a, Vec3 b, double ta, double tb, double t) {
        double span = tb - ta;
        if (Math.abs(span) < 1e-8) return a;
        double w = (t - ta) / span;
        return a.scale(1.0 - w).add(b.scale(w));
    }

    private static List<Vec3> dedupe(List<Vec3> raw, double minDist) {
        List<Vec3> out = new ArrayList<>(raw.size());
        double minSq = minDist * minDist;
        for (Vec3 p : raw) {
            if (out.isEmpty() || MsLists.last(out).distanceToSqr(p) > minSq) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * Sweeps a continuous, watertight 6-sided round tube along {@code rawPts} using Parallel Transport frames.
     * Adjacent segments share exact ring vertices so bends are completely seamless with zero gaps or twists.
     */
    public static void drawContinuousTube(PoseStack pose, VertexConsumer out, List<Vec3> rawPts,
                                          float radius, CableColor color, int light) {
        List<Vec3> pts = dedupe(rawPts, 1e-4);
        int n = pts.size();
        if (n < 2) return;

        Vec3[] tangents = new Vec3[n];
        for (int i = 0; i < n; i++) {
            if (i == 0) {
                tangents[i] = pts.get(1).subtract(pts.get(0)).normalize();
            } else if (i == n - 1) {
                tangents[i] = pts.get(n - 1).subtract(pts.get(n - 2)).normalize();
            } else {
                Vec3 dPrev = pts.get(i).subtract(pts.get(i - 1)).normalize();
                Vec3 dNext = pts.get(i + 1).subtract(pts.get(i)).normalize();
                Vec3 avg = dPrev.add(dNext);
                tangents[i] = avg.lengthSqr() > 1e-6 ? avg.normalize() : dNext;
            }
        }

        // Parallel-transport orthonormal frame (u, v) along the polyline
        Vec3 t0 = tangents[0];
        Vec3 ref = Math.abs(t0.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = t0.cross(ref).normalize();
        Vec3 v = t0.cross(u).normalize();

        Vec3[][] rings = new Vec3[n][SIDES];
        for (int i = 0; i < n; i++) {
            Vec3 ti = tangents[i];
            if (i > 0) {
                // Project previous u orthogonal to new tangent ti to minimize twist
                Vec3 proj = u.subtract(ti.scale(u.dot(ti)));
                if (proj.lengthSqr() < 1e-6) {
                    Vec3 fallback = Math.abs(ti.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
                    u = ti.cross(fallback).normalize();
                } else {
                    u = proj.normalize();
                }
                v = ti.cross(u).normalize();
            }
            Vec3 center = pts.get(i);
            for (int s = 0; s < SIDES; s++) {
                rings[i][s] = center.add(u.scale(COS6[s] * radius)).add(v.scale(SIN6[s] * radius));
            }
        }

        for (int i = 1; i < n; i++) {
            int segColor = (color == CableColor.TWEED && (i & 1) == 1) ? color.stripeColor : color.color;
            Vec3 cPrev = pts.get(i - 1);
            Vec3 cCurr = pts.get(i);
            for (int s = 0; s < SIDES; s++) {
                int next = (s + 1) % SIDES;
                Vec3 a0 = rings[i - 1][s];
                Vec3 a1 = rings[i - 1][next];
                Vec3 b1 = rings[i][next];
                Vec3 b0 = rings[i][s];
                Vec3 normal = a0.subtract(cPrev).add(a1.subtract(cPrev))
                        .add(b0.subtract(cCurr)).add(b1.subtract(cCurr));
                if (normal.lengthSqr() < 1e-10) continue;
                normal = normal.normalize();
                Mesh.quad(pose, out,
                        (float) a0.x, (float) a0.y, (float) a0.z,
                        (float) a1.x, (float) a1.y, (float) a1.z,
                        (float) b1.x, (float) b1.y, (float) b1.z,
                        (float) b0.x, (float) b0.y, (float) b0.z,
                        (float) normal.x, (float) normal.y, (float) normal.z,
                        segColor, light);
            }
        }
    }

    /** Straight 6-sided capped cylinder between {@code a} and {@code b} (for plugs & collars). */
    public static void drawCylinder(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b,
                                    float radius, int color, int light) {
        Vec3 delta = b.subtract(a);
        if (delta.lengthSqr() < 1e-9) return;
        Vec3 axis = delta.normalize();
        Vec3 ref = Math.abs(axis.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = axis.cross(ref).normalize();
        Vec3 v = axis.cross(u).normalize();

        Vec3[] ringA = new Vec3[SIDES];
        Vec3[] ringB = new Vec3[SIDES];
        for (int s = 0; s < SIDES; s++) {
            Vec3 offset = u.scale(COS6[s] * radius).add(v.scale(SIN6[s] * radius));
            ringA[s] = a.add(offset);
            ringB[s] = b.add(offset);
        }
        for (int s = 0; s < SIDES; s++) {
            int next = (s + 1) % SIDES;
            Vec3 a0 = ringA[s], a1 = ringA[next], b1 = ringB[next], b0 = ringB[s];
            Vec3 normal = a0.subtract(a).add(a1.subtract(a)).normalize();
            Mesh.quad(pose, out,
                    (float) a0.x, (float) a0.y, (float) a0.z,
                    (float) a1.x, (float) a1.y, (float) a1.z,
                    (float) b1.x, (float) b1.y, (float) b1.z,
                    (float) b0.x, (float) b0.y, (float) b0.z,
                    (float) normal.x, (float) normal.y, (float) normal.z,
                    color, light);
        }
        // Clean flat end-cap on b (so plugs never look hollow!)
        Vec3 capN = axis;
        for (int s = 1; s + 1 < SIDES; s += 2) {
            Vec3 p0 = ringB[0], p1 = ringB[s], p2 = ringB[s + 1], p3 = ringB[Math.min(SIDES - 1, s + 2)];
            Mesh.quad(pose, out,
                    (float) p0.x, (float) p0.y, (float) p0.z,
                    (float) p1.x, (float) p1.y, (float) p1.z,
                    (float) p2.x, (float) p2.y, (float) p2.z,
                    (float) p3.x, (float) p3.y, (float) p3.z,
                    (float) capN.x, (float) capN.y, (float) capN.z,
                    color, light);
        }
    }
}
