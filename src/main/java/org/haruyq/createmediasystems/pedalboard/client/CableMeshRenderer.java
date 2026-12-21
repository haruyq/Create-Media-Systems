package org.haruyq.createmediasystems.pedalboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.client.mesh.Mesh;
import org.haruyq.createmediasystems.pedalboard.BoardGeometry;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;

/**
 * Volumetric 3D cable and plug renderer:
 * - L-shaped 1/4" phone plugs & thin DC barrel plugs
 * - Board-internal patch/DC routing with surface waypoints & under-slat dives
 * - Floor-draping external cables (up to 15m) with dynamic tension & Tweed braid striping
 * - Floor-resting Waiting Shield Plugs
 */
public final class CableMeshRenderer {
    private static final float UNIT = 1f / 16f;
    private static final int CHROME = 0xD2D6DC;
    private static final int NICKEL = 0x9FA5AE;
    private static final int BOOT = 0x1A1B20;
    private static final int GOLD = 0xD6B056;

    private CableMeshRenderer() {
    }

    /** Renders a realistic plugged connector (1/4" L-plug or DC barrel) exiting {@code jackPos} along {@code dir}. */
    public static void drawPlug(PoseStack pose, VertexConsumer out, Vec3 jackPos, Vec3 dir,
                                boolean isDc, float scale, int light) {
        Vec3 forward = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        Vec3 up = Math.abs(forward.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 side = forward.cross(up).normalize();
        up = side.cross(forward).normalize();

        if (isDc) {
            float len = 0.065f * scale;
            float r = 0.014f * scale;
            drawTubeSegment(pose, out, jackPos, jackPos.add(forward.scale(len)), r, BOOT, light);
            drawTubeSegment(pose, out, jackPos.add(forward.scale(len * 0.85f)),
                    jackPos.add(forward.scale(len * 1.15f)), r * 0.72f, 0x262830, light);
        } else {
            // Metallic hex nut & L-plug barrel housing + black strain relief boot
            float neckLen = 0.035f * scale;
            float headLen = 0.070f * scale;
            float r = 0.022f * scale;
            Vec3 p1 = jackPos.add(forward.scale(neckLen));
            Vec3 p2 = p1.add(forward.scale(headLen));
            drawTubeSegment(pose, out, jackPos, p1, r * 0.78f, NICKEL, light);
            drawTubeSegment(pose, out, p1, p2, r * 1.12f, CHROME, light);
            // Strain relief ring
            drawTubeSegment(pose, out, p2, p2.add(forward.scale(0.022f * scale)), r * 0.82f, BOOT, light);
        }
    }

    /** Renders an unplugged gleaming 1/4" straight phone plug resting on the floor (Waiting Shield state). */
    public static void drawWaitingFloorPlug(PoseStack pose, VertexConsumer out, Vec3 restPos, Vec3 approachDir,
                                            CableColor color, int light) {
        Vec3 dir = new Vec3(approachDir.x, 0, approachDir.z);
        dir = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(1, 0, 0);
        Vec3 p0 = restPos.add(0, 0.018, 0);
        Vec3 pBoot = p0.add(dir.scale(0.045));
        Vec3 pBarrel = pBoot.add(dir.scale(0.11));
        Vec3 pSleeve = pBarrel.add(dir.scale(0.065));
        Vec3 pRing = pSleeve.add(dir.scale(0.012));
        Vec3 pTip = pRing.add(dir.scale(0.028));

        drawTubeSegment(pose, out, p0, pBoot, 0.018f, BOOT, light);
        drawTubeSegment(pose, out, pBoot, pBarrel, 0.024f, color == CableColor.TWEED ? GOLD : CHROME, light);
        drawTubeSegment(pose, out, pBarrel, pSleeve, 0.013f, CHROME, light);
        drawTubeSegment(pose, out, pSleeve, pRing, 0.013f, 0x101114, light);
        drawTubeSegment(pose, out, pRing, pTip, 0.014f, GOLD, light);
    }

    /** Draws all internal patch & DC cables on a pedalboard (in board-local block units relative to root block). */
    public static void drawBoardCables(PoseStack pose, VertexConsumer out, PedalboardBlockEntity board, int light) {
        BoardSize size = board.size();
        BoardSize.Finish finish = board.finish();
        List<MountedPedal> pedals = board.pedals();
        for (BoardCable cable : board.cables()) {
            MountedPedal from = board.pedal(cable.fromUnit());
            MountedPedal to = board.pedal(cable.toUnit());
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
            drawPlug(pose, out, aPos, aDir, isDc, PedalSpec.BOARD_SCALE, light);
            drawPlug(pose, out, bPos, bDir, isDc, PedalSpec.BOARD_SCALE, light);

            float exitDist = (isDc ? 0.075f : 0.115f) * PedalSpec.BOARD_SCALE;
            List<Vec3> control = new ArrayList<>();
            control.add(aPos.add(aDir.scale(exitDist)));

            // If either endpoint is under-mounted, drop cleanly under the slats!
            boolean startUnder = from.layer() == MountLayer.UNDER;
            boolean endUnder = to.layer() == MountLayer.UNDER;
            if (startUnder && cable.waypoints().isEmpty() && finish.slatted) {
                float uMid = (float) ((aBoard.x + bBoard.x) * 0.5);
                float vMid = (float) ((aBoard.z + bBoard.z) * 0.5);
                float underY = Math.max(0.25f, BoardGeometry.deckY(size, finish, vMid) - BoardGeometry.SLAT_THICKNESS - 0.35f);
                control.add(new Vec3(aBoard.x * UNIT, underY * UNIT, aBoard.z * UNIT));
                control.add(new Vec3(bBoard.x * UNIT, underY * UNIT, bBoard.z * UNIT));
            } else {
                for (Waypoint wp : cable.waypoints()) {
                    float y = wp.underBoard() && finish.slatted
                            ? Math.max(0.25f, BoardGeometry.deckY(size, finish, wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                            : BoardGeometry.deckY(size, finish, wp.v()) + 0.20f;
                    control.add(new Vec3(wp.u() * UNIT, y * UNIT, wp.v() * UNIT));
                }
                if (cable.waypoints().isEmpty() && !startUnder && !endUnder) {
                    // Gentle natural arc clearance above board deck between the two plugs
                    Vec3 mid = control.getFirst().lerp(bPos.add(bDir.scale(exitDist)), 0.5)
                            .add(aDir.add(bDir).scale(0.025));
                    float deckY = BoardGeometry.deckY(size, finish, (float) (mid.z / UNIT)) * UNIT + 0.012f;
                    control.add(new Vec3(mid.x, Math.max(mid.y, deckY), mid.z));
                }
            }
            control.add(bPos.add(bDir.scale(exitDist)));

            float radius = isDc ? 0.0055f : 0.0095f;
            drawSmoothPolyline(pose, out, control, radius, cable.color(), light, 5);
        }
    }

    /**
     * Draws a realistic draping external cable between two world points (with natural sag, floor clamping,
     * and dynamic tension tightening as length approaches {@code maxLength}).
     */
    public static void drawFloorDrapedCable(PoseStack pose, VertexConsumer out,
                                            Vec3 fromPos, Vec3 fromDir, Vec3 toPos, Vec3 toDir,
                                            float radius, CableColor color, double maxLength,
                                            double floorY, int light) {
        double dist = fromPos.distanceTo(toPos);
        double slackRatio = Math.clamp(1.0 - dist / Math.max(1.0, maxLength), 0.0, 1.0);
        // Pull taut near 15m limit!
        double sag = Math.min(0.85, (0.12 + dist * 0.08) * Math.pow(slackRatio, 0.75));
        int segments = Math.clamp((int) Math.ceil(dist * 5.0), 10, 48);

        Vec3 p0 = fromPos;
        Vec3 c0 = fromPos.add(fromDir.scale(Math.min(0.18, dist * 0.25)));
        Vec3 c1 = toPos.add(toDir.scale(Math.min(0.18, dist * 0.25)));
        Vec3 p3 = toPos;

        List<Vec3> pts = new ArrayList<>(segments + 1);
        for (int i = 0; i <= segments; i++) {
            double t = i / (double) segments;
            double u = 1 - t;
            Vec3 b = p0.scale(u * u * u)
                    .add(c0.scale(3 * u * u * t))
                    .add(c1.scale(3 * u * t * t))
                    .add(p3.scale(t * t * t));
            double drop = sag * 4.0 * t * (1.0 - t);
            double y = b.y - drop;
            // Rest gracefully on stage floor instead of clipping underground!
            double minY = floorY + radius + 0.004;
            if (i > 0 && i < segments && y < minY) {
                y = minY;
            }
            pts.add(new Vec3(b.x, y, b.z));
        }
        drawPolylineRaw(pose, out, pts, radius, color, light);
    }

    /** Draws a smooth Catmull-Rom / corner-filleted 3D tube through a list of control points. */
    public static void drawSmoothPolyline(PoseStack pose, VertexConsumer out, List<Vec3> control,
                                          float radius, CableColor color, int light, int subSteps) {
        if (control.size() < 2) return;
        List<Vec3> pts = new ArrayList<>();
        pts.add(control.getFirst());
        for (int i = 0; i < control.size() - 1; i++) {
            Vec3 p0 = control.get(Math.max(0, i - 1));
            Vec3 p1 = control.get(i);
            Vec3 p2 = control.get(i + 1);
            Vec3 p3 = control.get(Math.min(control.size() - 1, i + 2));
            for (int s = 1; s <= subSteps; s++) {
                double t = s / (double) subSteps;
                pts.add(catmullRom(p0, p1, p2, p3, t));
            }
        }
        drawPolylineRaw(pose, out, pts, radius, color, light);
    }

    private static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        double x = 0.5 * ((2 * p1.x) + (-p0.x + p2.x) * t
                + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2
                + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3);
        double y = 0.5 * ((2 * p1.y) + (-p0.y + p2.y) * t
                + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2
                + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3);
        double z = 0.5 * ((2 * p1.z) + (-p0.z + p2.z) * t
                + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * t2
                + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * t3);
        return new Vec3(x, y, z);
    }

    public static void drawPolylineRaw(PoseStack pose, VertexConsumer out, List<Vec3> pts,
                                       float radius, CableColor color, int light) {
        for (int i = 1; i < pts.size(); i++) {
            int segColor = (color == CableColor.TWEED && (i & 1) == 1) ? color.stripeColor : color.color;
            drawTubeSegment(pose, out, pts.get(i - 1), pts.get(i), radius, segColor, light);
        }
    }

    /** Volumetric 4-sided 3D tube segment between {@code a} and {@code b}. */
    public static void drawTubeSegment(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b,
                                       float radius, int color, int light) {
        Vec3 delta = b.subtract(a);
        if (delta.lengthSqr() < 1e-9) return;
        Vec3 axis = delta.normalize();
        Vec3 ref = Math.abs(axis.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = axis.cross(ref).normalize().scale(radius);
        Vec3 v = axis.cross(u).normalize().scale(radius);

        Vec3[] ring = {u, v, u.scale(-1), v.scale(-1)};
        for (int s = 0; s < 4; s++) {
            Vec3 r0 = ring[s];
            Vec3 r1 = ring[(s + 1) & 3];
            Vec3 n = r0.add(r1).normalize();
            Vec3 a0 = a.add(r0), a1 = a.add(r1), b1 = b.add(r1), b0 = b.add(r0);
            Mesh.quad(pose, out,
                    (float) a0.x, (float) a0.y, (float) a0.z,
                    (float) a1.x, (float) a1.y, (float) a1.z,
                    (float) b1.x, (float) b1.y, (float) b1.z,
                    (float) b0.x, (float) b0.y, (float) b0.z,
                    (float) n.x, (float) n.y, (float) n.z,
                    color, light);
        }
    }
}
