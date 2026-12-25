package org.haruyq.mediasystems.pedalboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.client.BlockMeshCache;
import org.haruyq.mediasystems.client.BoundedBlockEntityRenderer;
import org.haruyq.mediasystems.client.IrisCompat;
import org.haruyq.mediasystems.client.mesh.Mesh;
import org.haruyq.mediasystems.items.instrument.WearableInstruments;
import org.haruyq.mediasystems.pedalboard.BoardGeometry;
import org.haruyq.mediasystems.pedalboard.BoardSize;
import org.haruyq.mediasystems.pedalboard.CableColor;
import org.haruyq.mediasystems.pedalboard.JackAddress;
import org.haruyq.mediasystems.pedalboard.PedalBlock;
import org.haruyq.mediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalCableItem;
import org.haruyq.mediasystems.pedalboard.PedalItem;
import org.haruyq.mediasystems.pedalboard.PedalNetworkData;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot.InstrumentLink;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot.WaitingCable;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot.WorldCable;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalboardContents;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.Waypoint;
import org.haruyq.mediasystems.pedalboard.PedalboardItem;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * BlockEntityRenderers, world-stage cable renderer (external cables, floor waiting plugs, live 15m player shields,
 * glowing connectable jack port beacons + floating tags, routing previews), and 3D item renderers.
 */
public final class PedalboardRenderers {
    private static final float UNIT = 1f / 16f;

    private PedalboardRenderers() {
    }

    /** Renders 1.0x floor-placed pedals. */
    public static final class FloorPedalRenderer implements BlockEntityRenderer<PedalBlockEntity> {
        @Override
        public void render(PedalBlockEntity pedal, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay) {
            if (pedal.getLevel() == null) return;
            PedalSpec spec = pedal.spec();
            if (spec == null) return;
            int above = LevelRenderer.getLightColor(pedal.getLevel(), pedal.getBlockPos().above());
            Direction facing = pedal.getBlockState().getValue(PedalBlock.FACING);
            long now = System.nanoTime();
            long pressedAt = pedal.pressedAt();
            boolean stomping = PedalMeshRenderer.isPressing(pressedAt, now);
            var reading = spec.id.equals(PedalRegistry.TUNER_ID)
                    ? PedalClientState.tunerReading(pedal.getBlockPos().asLong(), -1) : null;
            PedalState state = pedal.pedalState();

            if (!stomping && BlockMeshCache.canCache(pedal, buffers)) {
                boolean liveTuner = reading != null;
                long h = hashFloorPedal(spec, state, facing, above, overlay, liveTuner);
                BlockMeshCache.render(pedal, 0, pose, buffers, h, (p, b) -> {
                    p.pushPose();
                    p.translate(0.5, 0, 0.5);
                    p.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
                    p.translate(-0.5, 0, -0.5);
                    PedalMeshRenderer.drawPedal(p, b, spec, state, true, 0L, 0L, null,
                            false, !liveTuner, above, overlay);
                    p.popPose();
                });
                if (liveTuner) {
                    pose.pushPose();
                    pose.translate(0.5, 0, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
                    pose.translate(-0.5, 0, -0.5);
                    PedalMeshRenderer.drawTunerLedDisplay(pose, buffers, state, true, reading, above);
                    pose.popPose();
                }
                return;
            }

            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            pose.translate(-0.5, 0, -0.5);
            PedalMeshRenderer.drawPedal(pose, buffers, spec, state, true,
                    pressedAt, now, reading, false, true, above, overlay);
            pose.popPose();
        }

        static long hashFloorPedal(PedalSpec spec, PedalState state, Direction facing, int light, int overlay,
                                   boolean liveTuner) {
            long h = BlockMeshCache.hashInit();
            h = BlockMeshCache.hashInt(h, spec.id.hashCode());
            h = BlockMeshCache.hashInt(h, facing.ordinal());
            h = BlockMeshCache.hashInt(h, light);
            h = BlockMeshCache.hashInt(h, overlay);
            h = BlockMeshCache.hashBool(h, state.enabled());
            h = BlockMeshCache.hashBool(h, liveTuner);
            int n = state.count();
            h = BlockMeshCache.hashInt(h, n);
            for (int i = 0; i < n; i++) {
                h = BlockMeshCache.hashInt(h, state.value(i));
            }
            return h;
        }
    }

    /** Renders multi-block pedalboards: angled slats/hardcase, under-mount PSU, risers, angled pedals, cables, and ghost preview! */
    public static final class BoardRenderer implements BoundedBlockEntityRenderer<PedalboardBlockEntity> {
        @Override
        public void render(PedalboardBlockEntity board, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay) {
            Level level = board.getLevel();
            if (level == null) return;
            BoardSize size = board.size();
            BoardSize.Finish finish = board.finish();
            Direction facing = board.facing();
            BlockPos boardPos = board.getBlockPos();
            int lit = LevelRenderer.getLightColor(level, boardPos.above());
            long now = System.nanoTime();
            List<MountedPedal> all = board.pedalsView();
            var snap = PedalClientState.snapshot();
            long posLong = boardPos.asLong();

            var preview = PedalboardInteraction.preview();
            boolean showPreview = preview != null && preview.boardRoot().equals(boardPos);
            var pending = PedalboardInteraction.pendingCable();
            boolean showWaypoints = pending != null && pending.start().isBoard()
                    && pending.start().pos().equals(boardPos) && !pending.waypoints().isEmpty();

            if (BlockMeshCache.canCache(board, buffers)) {
                long h = BlockMeshCache.hashInit();
                h = BlockMeshCache.hashInt(h, size.ordinal());
                h = BlockMeshCache.hashInt(h, finish.ordinal());
                h = BlockMeshCache.hashInt(h, facing.ordinal());
                h = BlockMeshCache.hashInt(h, lit);
                h = BlockMeshCache.hashInt(h, overlay);
                h = BlockMeshCache.hashInt(h, board.visualRevision());

                boolean anyDynamic = false;
                for (int i = 0, n = all.size(); i < n; i++) {
                    MountedPedal unit = all.get(i);
                    boolean powered = board.isUnitPowered(unit)
                            || snap.hasExternalDcPower(level, boardPos, unit.unitId(), "dc");
                    boolean stomping = PedalMeshRenderer.isPressing(board.pressedAt(unit.unitId()), now);
                    boolean liveTuner = unit.state().pedalId().equals(PedalRegistry.TUNER_ID)
                            && PedalClientState.tunerReading(posLong, unit.unitId()) != null;
                    h = BlockMeshCache.hashBool(h, powered);
                    h = BlockMeshCache.hashBool(h, stomping);
                    h = BlockMeshCache.hashBool(h, liveTuner);
                    if (stomping || liveTuner) {
                        anyDynamic = true;
                    }
                }

                // Slot 0: static GPU VBO covering board frame, internal cables, and all non-stomping mounted pedals.
                BlockMeshCache.render(board, 0, pose, buffers, h, (p, b) -> {
                    p.pushPose();
                    transformToBoardSpace(p, facing, size);
                    VertexConsumer solid = b.getBuffer(Mesh.solid());
                    PedalMeshRenderer.drawBoardFrame(p, solid, size, finish, lit);
                    CableMeshRenderer.drawBoardCables(p, solid, size, finish, all, board.cablesView(), lit);
                    for (int i = 0, n = all.size(); i < n; i++) {
                        MountedPedal unit = all.get(i);
                        if (PedalMeshRenderer.isPressing(board.pressedAt(unit.unitId()), now)) continue;
                        PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                        if (spec == null) continue;
                        boolean powered = board.isUnitPowered(unit)
                                || snap.hasExternalDcPower(level, boardPos, unit.unitId(), "dc");
                        boolean liveTuner = spec.id.equals(PedalRegistry.TUNER_ID)
                                && PedalClientState.tunerReading(posLong, unit.unitId()) != null;
                        p.pushPose();
                        applyMountedPedalTransform(p, size, finish, all, unit, spec);
                        PedalMeshRenderer.drawPedal(p, b, spec, unit.state(), powered,
                                0L, 0L, null, true, !liveTuner, lit, overlay);
                        p.popPose();
                    }
                    p.popPose();
                });

                if (!anyDynamic && !showPreview && !showWaypoints) {
                    return;
                }

                pose.pushPose();
                transformToBoardSpace(pose, facing, size);
                if (anyDynamic) {
                    for (int i = 0, n = all.size(); i < n; i++) {
                        MountedPedal unit = all.get(i);
                        long pressed = board.pressedAt(unit.unitId());
                        boolean stomping = PedalMeshRenderer.isPressing(pressed, now);
                        var reading = unit.state().pedalId().equals(PedalRegistry.TUNER_ID)
                                ? PedalClientState.tunerReading(posLong, unit.unitId()) : null;
                        if (!stomping && reading == null) continue;
                        PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                        if (spec == null) continue;
                        boolean powered = board.isUnitPowered(unit)
                                || snap.hasExternalDcPower(level, boardPos, unit.unitId(), "dc");
                        pose.pushPose();
                        applyMountedPedalTransform(pose, size, finish, all, unit, spec);
                        if (stomping) {
                            PedalMeshRenderer.drawPedal(pose, buffers, spec, unit.state(), powered,
                                    pressed, now, reading, true, true, lit, overlay);
                        } else {
                            PedalMeshRenderer.drawTunerLedDisplay(pose, buffers, unit.state(), powered, reading, lit);
                        }
                        pose.popPose();
                    }
                }
                if (showPreview) {
                    drawGhostPreview(pose, buffers, size, finish, all, preview);
                }
                if (showWaypoints) {
                    drawPendingWaypoints(pose, buffers, size, finish, pending);
                }
                pose.popPose();
                return;
            }

            pose.pushPose();
            transformToBoardSpace(pose, facing, size);

            // 1. Frame (slats + velcro OR flat hardcase tray) + internal patch & DC cables (all on solid buffer)
            VertexConsumer solid = buffers.getBuffer(Mesh.solid());
            PedalMeshRenderer.drawBoardFrame(pose, solid, size, finish, lit);
            CableMeshRenderer.drawBoardCables(pose, solid, size, finish, all, board.cablesView(), lit);

            // 2. All mounted pedals (TOP, ON_RISER, and UNDER-mounted Power Supply!)
            for (int i = 0, n = all.size(); i < n; i++) {
                MountedPedal unit = all.get(i);
                PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                if (spec == null) continue;
                boolean powered = board.isUnitPowered(unit)
                        || snap.hasExternalDcPower(level, boardPos, unit.unitId(), "dc");
                var reading = spec.id.equals(PedalRegistry.TUNER_ID)
                        ? PedalClientState.tunerReading(posLong, unit.unitId()) : null;

                pose.pushPose();
                applyMountedPedalTransform(pose, size, finish, all, unit, spec);
                PedalMeshRenderer.drawPedal(pose, buffers, spec, unit.state(), powered,
                        board.pressedAt(unit.unitId()), now, reading, true, true, lit, overlay);
                pose.popPose();
            }

            // 3. Live translucent ghost preview when aiming a PedalItem at THIS board!
            if (showPreview) {
                drawGhostPreview(pose, buffers, size, finish, all, preview);
            }

            // 4. Pending internal waypoint markers while routing Patch / DC cables on THIS board!
            if (showWaypoints) {
                drawPendingWaypoints(pose, buffers, size, finish, pending);
            }

            pose.popPose();
        }

        private static void drawGhostPreview(PoseStack pose, MultiBufferSource buffers, BoardSize size,
                                             BoardSize.Finish finish, List<MountedPedal> all,
                                             PedalboardInteraction.PlacementPreview preview) {
            MountedPedal ghost = new MountedPedal(-1, preview.u(), preview.v(), preview.yawDeg(),
                    preview.check().resolvedLayer(), preview.check().riserUnitId(), preview.spec().defaultState());
            pose.pushPose();
            applyMountedPedalTransform(pose, size, finish, all, ghost, preview.spec());
            PedalMeshRenderer.drawGhostPedal(pose, buffers, preview.spec(), preview.check().valid());
            pose.popPose();
        }

        private static void drawPendingWaypoints(PoseStack pose, MultiBufferSource buffers, BoardSize size,
                                                 BoardSize.Finish finish, PedalboardInteraction.PendingCable pending) {
            VertexConsumer em = buffers.getBuffer(Mesh.emissive());
            for (Waypoint wp : pending.waypoints()) {
                float y = wp.underBoard() && finish.slatted
                        ? Math.max(0.28f, BoardGeometry.deckY(size, finish, wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                        : BoardGeometry.deckY(size, finish, wp.v()) + 0.22f;
                int col = wp.underBoard() ? 0x55AAFF : 0x55FF88;
                PedalMeshRenderer.boxPx(pose, em, wp.u() - 0.28f, y - 0.15f, wp.v() - 0.28f,
                        wp.u() + 0.28f, y + 0.20f, wp.v() + 0.28f, col, Mesh.FULL_BRIGHT);
            }
        }

        @Override
        public boolean shouldRenderOffScreen(PedalboardBlockEntity board) {
            return true;
        }

        @Override
        public AABB renderBoundingBox(PedalboardBlockEntity board) {
            return new AABB(board.getBlockPos()).inflate(3.5, 1.5, 3.5);
        }
    }

    /** Transforms PoseStack from root block origin (0,0,0) into board-local (u, y, v) space scaled by 1/16. */
    static void transformToBoardSpace(PoseStack pose, Direction facing, BoardSize size) {
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(-0.5, 0, -(size.depthBlocks - 0.5));
    }

    /** Applies exact tilted deck + (u, v) + yawDeg + BOARD_SCALE transform matching {@link BoardGeometry#pedalLocalToBoard}. */
    static void applyMountedPedalTransform(PoseStack pose, BoardSize size, BoardSize.Finish finish,
                                           List<MountedPedal> all, MountedPedal unit, PedalSpec spec) {
        float baseY = BoardGeometry.mountBaseY(size, finish, all, unit, spec);
        float tilt = BoardGeometry.tiltDegrees(size, finish);
        float scale = PedalSpec.BOARD_SCALE;

        pose.translate(unit.u() * UNIT, baseY * UNIT, unit.v() * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(tilt));
        pose.mulPose(Axis.YP.rotationDegrees(-unit.yawDeg()));
        pose.scale(scale, scale, scale);
        pose.translate(-spec.centerX() * UNIT, 0, -spec.centerZ() * UNIT);
    }

    /** Renders world-space cables, floor waiting plugs, live 15m guitar shields, glowing jack port indicators & labels. */
    public static void renderWorldCables(MsClientEvents.LevelRenderContext event) {
        if (IrisCompat.shadowPass()) return;
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;

        Camera camera = event.camera();
        Vec3 cam = camera.getPosition();
        float partial = org.haruyq.mediasystems.client.MsClientCompat.partialTick(camera);
        PoseStack pose = event.poseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var snap = PedalClientState.snapshot();

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        // === PASS 1: ALL SOLID WORLD CABLES & PLUGS ===
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());

        // 1a. Cross-block world cables (Board <-> Board, Board <-> Mixer/Speaker, Floor Pedal <-> Floor Pedal)
        for (WorldCable c : snap.cables()) {
            Vec3 fromPos = c.from().worldPosition(level);
            Vec3 toPos = c.to().worldPosition(level);
            if (fromPos == null || toPos == null) continue;
            if (fromPos.distanceToSqr(cam) > 64 * 64 && toPos.distanceToSqr(cam) > 64 * 64) continue;
            Vec3 fromDir = c.from().worldDirection(level);
            Vec3 toDir = c.to().worldDirection(level);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(fromPos.lerp(toPos, 0.5)));
            boolean isDc = c.kind() == PedalCableItem.Kind.DC;
            boolean isSpeaker = c.kind() == PedalCableItem.Kind.SPEAKER;
            float plugScaleFrom = c.from().isBoard() ? PedalSpec.BOARD_SCALE : (isSpeaker ? 0.96f : 0.80f);
            float plugScaleTo = c.to().isBoard() ? PedalSpec.BOARD_SCALE : (isSpeaker ? 0.96f : 0.80f);

            Vec3 fromTip = CableMeshRenderer.drawPlug(pose, solid, fromPos, fromDir, isDc, plugScaleFrom, light);
            Vec3 toTip = CableMeshRenderer.drawPlug(pose, solid, toPos, toDir, isDc, plugScaleTo, light);
            boolean sameBoard = c.from().isBoard() && c.to().isBoard() && c.from().pos().equals(c.to().pos());
            double floorY = sameBoard
                    ? Math.min(fromPos.y, toPos.y) - 0.025
                    : Math.min(Math.floor(fromPos.y), Math.floor(toPos.y));
            float radius = isDc ? 0.0052f : (isSpeaker ? 0.0112f : 0.0076f);
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    fromTip, fromDir, toTip, toDir,
                    radius, c.color(), c.kind().maxLength, floorY, light);
        }

        // 1b. Floor Waiting Shield Plugs
        for (WaitingCable w : snap.waiting()) {
            Vec3 anchorPos = w.anchor().worldPosition(level);
            if (anchorPos == null || anchorPos.distanceToSqr(cam) > 64 * 64) continue;
            Vec3 anchorDir = w.anchor().worldDirection(level);
            Vec3 restPos = w.restPos();
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(restPos));
            float plugScale = w.anchor().isBoard() ? PedalSpec.BOARD_SCALE : 0.80f;
            Vec3 anchorTip = CableMeshRenderer.drawPlug(pose, solid, anchorPos, anchorDir, false, plugScale, light);

            Vec3 approach = restPos.subtract(anchorPos);
            Vec3 horiz = new Vec3(approach.x, 0, approach.z);
            Vec3 plugDir = horiz.lengthSqr() > 1e-5 ? horiz.normalize() : anchorDir;
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    anchorTip, anchorDir,
                    restPos.add(0, 0.018, 0), plugDir.scale(-1),
                    0.0076f, w.color(), 4.0, Math.floor(restPos.y), light);
            CableMeshRenderer.drawWaitingFloorPlug(pose, solid, restPos, plugDir, w.color(), light);
        }

        // 1c. Live 15m Shield Cables plugged straight into the guitar's recessed output boat jack (or keytar jack)!
        for (InstrumentLink link : snap.instruments()) {
            Player performer = level.getPlayerByUUID(link.playerId());
            Vec3 anchorPos = link.target().worldPosition(level);
            if (performer == null || anchorPos == null) continue;
            if (performer.position().distanceToSqr(cam) > 64 * 64 && anchorPos.distanceToSqr(cam) > 64 * 64) continue;

            var rendered = PedalClientState.renderedJack(performer.getUUID());
            Vec3 jackAtGuitar;
            Vec3 plugExitDir;
            if (rendered != null) {
                jackAtGuitar = rendered.worldPos();
                plugExitDir = rendered.worldExitDir();
            } else {
                var fallback = fallbackInstrumentJack(performer, partial);
                jackAtGuitar = fallback.worldPos();
                plugExitDir = fallback.worldExitDir();
            }

            Vec3 anchorDir = link.target().worldDirection(level);
            int light = LevelRenderer.getLightColor(level, performer.blockPosition());
            float plugScale = link.target().isBoard() ? PedalSpec.BOARD_SCALE : 0.80f;

            Vec3 anchorTip = CableMeshRenderer.drawPlug(pose, solid, anchorPos, anchorDir, false, plugScale, light);
            // Seat the 1/4" phone plug cleanly inside the Stratocaster's chrome boat recess!
            Vec3 seatedBase = jackAtGuitar.subtract(plugExitDir.scale(0.004));
            Vec3 guitarTip = CableMeshRenderer.drawPlug(pose, solid, seatedBase, plugExitDir, false, 0.44f, light);

            double floorY = Math.min(Math.floor(anchorPos.y), Math.floor(performer.getY(partial)));
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    guitarTip, plugExitDir, anchorTip, anchorDir,
                    0.0076f, link.color(), PedalNetworkData.MAX_SHIELD_LENGTH, floorY, light);
        }

        buffers.endBatch(Mesh.solid());

        // === PASS 2: LIVE CABLE ROUTING PREVIEW LINE (port boxes are drawn cleanly by Create Outliner!) ===
        var pending = PedalboardInteraction.pendingCable();
        var hovered = PedalboardInteraction.hoveredJack();
        if (pending != null && mc.player != null) {
            Vec3 startPos = pending.start().worldPosition(level);
            if (startPos != null) {
                VertexConsumer em = buffers.getBuffer(Mesh.emissive());
                Vec3 endPos = hovered != null ? hovered.worldPos()
                        : (mc.hitResult instanceof BlockHitResult hit ? hit.getLocation()
                        : mc.player.getEyePosition(partial).add(mc.player.getLookAngle().scale(2.5)));
                List<Vec3> previewPts = new ArrayList<>();
                previewPts.add(startPos);
                if (pending.start().isBoard() && level.getBlockEntity(pending.start().pos()) instanceof PedalboardBlockEntity board) {
                    for (Waypoint wp : pending.waypoints()) {
                        float y = wp.underBoard() && board.finish().slatted
                                ? Math.max(0.28f, BoardGeometry.deckY(board.size(), board.finish(), wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                                : BoardGeometry.deckY(board.size(), board.finish(), wp.v()) + 0.22f;
                        previewPts.add(BoardGeometry.boardToWorld(board.getBlockPos(), board.facing(), board.size(), wp.u(), y, wp.v()));
                    }
                }
                previewPts.add(endPos);
                double len = startPos.distanceTo(endPos);
                CableColor col = len > pending.kind().maxLength ? CableColor.RED : pending.color();
                CableMeshRenderer.drawSmoothPolyline(pose, em,
                        previewPts, pending.kind() == PedalCableItem.Kind.DC ? 0.0055f : 0.0095f, col, Mesh.FULL_BRIGHT, 4);
                buffers.endBatch(Mesh.emissive());
            }
        }

        pose.popPose();
    }

    /**
     * Exact fallback reproducing {@code InstrumentClient}'s player-body -> Stratocaster mount matrix
     * for frames where the player wasn't drawn in-frustum (e.g., off-screen or non-empty offhand).
     */
    private static PedalClientState.RenderedJack fallbackInstrumentJack(Player player, float partial) {
        Vec3 base = player.getPosition(partial);
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        float scale = player.getScale() * 0.9375f;
        float deg = Mth.DEG_TO_RAD;

        Matrix4f mat = new Matrix4f()
                .translate((float) base.x, (float) base.y, (float) base.z)
                .rotateY((180f - bodyYaw) * deg)
                .scale(-scale, -scale, scale)
                .translate(0f, -1.501f + (player.isCrouching() ? 0.2f : 0f), 0f);

        if (WearableInstruments.ready(player)) {
            Vector3f p0 = mat.transformPosition(new Vector3f(-0.34f, 0.56f, -0.22f));
            Vector3f p1 = mat.transformPosition(new Vector3f(-0.40f, 0.60f, -0.24f));
            return new PedalClientState.RenderedJack(
                    new Vec3(p0.x, p0.y, p0.z),
                    new Vec3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z).normalize(), 0);
        }

        // Exact InstrumentPlayerPose.STRATOCASTER mount transform + stratocaster.mesh.json recessed_output_jack coords!
        mat.translate(-0.164f, 0.59f, -0.214f)
                .rotateY(18f * deg)
                .rotateX(149f * deg)
                .rotateZ(10f * deg);
        Vector3f p0 = mat.transformPosition(new Vector3f(-0.052f, -0.091f, 0.0235f));
        Vector3f p1 = mat.transformPosition(new Vector3f(-0.072f, -0.123f, 0.0655f));
        return new PedalClientState.RenderedJack(
                new Vec3(p0.x, p0.y, p0.z),
                new Vec3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z).normalize(), 0);
    }

    /** Crisp 3D item renderer for all procedural pedals & portable loaded pedalboards (including cables!). */
    public static final class ItemRenderer extends BlockEntityWithoutLevelRenderer {
        public ItemRenderer() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                 MultiBufferSource buffers, int light, int overlay) {
            if (stack.getItem() instanceof PedalItem pedalItem) {
                PedalSpec spec = pedalItem.spec();
                if (spec == null) return;
                PedalState state = PedalItem.stateOf(stack, pedalItem.pedalId());
                PedalMeshRenderer.drawPedal(pose, buffers, spec, state, state.enabled(), 0, 0, null, true, light, overlay);
                return;
            }
            if (stack.getItem() instanceof PedalboardItem boardItem) {
                BoardSize size = boardItem.size;
                PedalboardContents contents = PedalboardItem.contentsOf(stack);
                pose.pushPose();
                float fit = 1f / Math.max(size.widthBlocks, size.depthBlocks);
                pose.translate(0.5, 0.0, 0.5);
                pose.scale(fit, fit, fit);
                pose.translate(-size.widthBlocks * 0.5, 0.0, -size.depthBlocks * 0.5);
                VertexConsumer solid = buffers.getBuffer(Mesh.solid());
                PedalMeshRenderer.drawBoardFrame(pose, solid, size, contents.finish(), light);
                CableMeshRenderer.drawBoardCables(pose, solid, size, contents.finish(),
                        contents.pedals(), contents.cables(), light);
                for (MountedPedal unit : contents.pedals()) {
                    PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                    if (spec == null) continue;
                    pose.pushPose();
                    applyMountedPedalTransform(pose, size, contents.finish(), contents.pedals(), unit, spec);
                    PedalMeshRenderer.drawPedal(pose, buffers, spec, unit.state(), false, 0, 0, null, true, light, overlay);
                    pose.popPose();
                }
                pose.popPose();
            }
        }
    }
}
