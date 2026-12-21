package org.haruyq.createmediasystems.pedalboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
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
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.client.IrisCompat;
import org.haruyq.createmediasystems.client.mesh.Mesh;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments;
import org.haruyq.createmediasystems.pedalboard.BoardGeometry;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.JackAddress;
import org.haruyq.createmediasystems.pedalboard.PedalBlock;
import org.haruyq.createmediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalItem;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkData;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.InstrumentLink;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WaitingCable;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WorldCable;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;
import org.haruyq.createmediasystems.pedalboard.PedalboardItem;

/**
 * BlockEntityRenderers, world-stage cable renderer (external cables, floor waiting plugs, live 15m player shields,
 * jack hover highlights, and routing previews), and 3D item renderers for pedals and portable loaded pedalboards.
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
            var reading = spec.id.equals(PedalRegistry.TUNER_ID)
                    ? PedalClientState.tunerReading(pedal.getBlockPos().asLong(), -1) : null;

            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            pose.translate(-0.5, 0, -0.5);
            PedalMeshRenderer.drawPedal(pose, buffers, spec, pedal.pedalState(), true,
                    pedal.pressedAt(), System.nanoTime(), reading, false, above, overlay);
            pose.popPose();
        }
    }

    /** Renders multi-block pedalboards: angled slats/hardcase, under-mount PSU, risers, angled pedals, cables, and ghost preview! */
    public static final class BoardRenderer implements BlockEntityRenderer<PedalboardBlockEntity> {
        @Override
        public void render(PedalboardBlockEntity board, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay) {
            if (board.getLevel() == null) return;
            BoardSize size = board.size();
            BoardSize.Finish finish = board.finish();
            Direction facing = board.facing();
            int lit = LevelRenderer.getLightColor(board.getLevel(), board.getBlockPos().above());
            long now = System.nanoTime();

            pose.pushPose();
            transformToBoardSpace(pose, facing, size);

            // 1. Frame (slats + velcro OR flat hardcase tray)
            VertexConsumer solid = buffers.getBuffer(Mesh.solid());
            PedalMeshRenderer.drawBoardFrame(pose, solid, size, finish, lit);

            // 2. Internal patch & DC cables (with realistic L-plugs, waypoints & under-slat dives!)
            CableMeshRenderer.drawBoardCables(pose, solid, board, lit);

            // 3. All mounted pedals (TOP, ON_RISER, and UNDER-mounted Power Supply!)
            List<MountedPedal> all = board.pedals();
            for (MountedPedal unit : all) {
                PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                if (spec == null) continue;
                boolean powered = board.isUnitPowered(unit.unitId())
                        || PedalClientState.snapshot().hasExternalDcPower(board.getLevel(),
                        JackAddress.board(board.getBlockPos(), unit.unitId(), "dc"));
                var reading = spec.id.equals(PedalRegistry.TUNER_ID)
                        ? PedalClientState.tunerReading(board.getBlockPos().asLong(), unit.unitId()) : null;

                pose.pushPose();
                applyMountedPedalTransform(pose, size, finish, all, unit, spec);
                PedalMeshRenderer.drawPedal(pose, buffers, spec, unit.state(), powered,
                        board.pressedAt(unit.unitId()), now, reading, true, lit, overlay);
                pose.popPose();
            }

            // 4. Live translucent ghost preview when aiming a PedalItem at THIS board!
            var preview = PedalboardInteraction.preview();
            if (preview != null && preview.boardRoot().equals(board.getBlockPos())) {
                MountedPedal ghost = new MountedPedal(-1, preview.u(), preview.v(), preview.yawDeg(),
                        preview.check().resolvedLayer(), preview.check().riserUnitId(), preview.spec().defaultState());
                pose.pushPose();
                applyMountedPedalTransform(pose, size, finish, all, ghost, preview.spec());
                PedalMeshRenderer.drawGhostPedal(pose, buffers, preview.spec(), preview.check().valid());
                pose.popPose();
            }

            // 5. Pending internal waypoint markers while routing Patch / DC cables on THIS board!
            var pending = PedalboardInteraction.pendingCable();
            if (pending != null && pending.start().isBoard() && pending.start().pos().equals(board.getBlockPos())
                    && !pending.waypoints().isEmpty()) {
                VertexConsumer em = buffers.getBuffer(Mesh.emissive());
                for (Waypoint wp : pending.waypoints()) {
                    float y = wp.underBoard() && finish.slatted
                            ? Math.max(0.25f, BoardGeometry.deckY(size, finish, wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                            : BoardGeometry.deckY(size, finish, wp.v()) + 0.22f;
                    int col = wp.underBoard() ? 0x55AAFF : 0x55FF88;
                    PedalMeshRenderer.boxPx(pose, em, wp.u() - 0.28f, y - 0.15f, wp.v() - 0.28f,
                            wp.u() + 0.28f, y + 0.20f, wp.v() + 0.28f, col, Mesh.FULL_BRIGHT);
                }
            }

            pose.popPose();
        }

        @Override
        public boolean shouldRenderOffScreen(PedalboardBlockEntity board) {
            return true;
        }

        @Override
        public AABB getRenderBoundingBox(PedalboardBlockEntity board) {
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
        // Positive yawDeg rotates +X toward +Z (clockwise from above), matching BoardGeometry cos/sin!
        pose.mulPose(Axis.YP.rotationDegrees(-unit.yawDeg()));
        pose.scale(scale, scale, scale);
        pose.translate(-spec.centerX() * UNIT, 0, -spec.centerZ() * UNIT);
    }

    /** Renders world-space cables: cross-block cables, floor waiting plugs, live 15m guitar shields, and routing previews. */
    public static void renderWorldCables(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (IrisCompat.shadowPass()) return;
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;

        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getCamera().getPartialTickTime();
        PoseStack pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());
        var snap = PedalClientState.snapshot();

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        // 1. Cross-block world cables (Board <-> Board, Board <-> Mixer/Speaker, Floor Pedal <-> Floor Pedal)
        for (WorldCable c : snap.cables()) {
            Vec3 fromPos = c.from().worldPosition(level);
            Vec3 toPos = c.to().worldPosition(level);
            if (fromPos == null || toPos == null) continue;
            if (fromPos.distanceToSqr(cam) > 64 * 64 && toPos.distanceToSqr(cam) > 64 * 64) continue;
            Vec3 fromDir = c.from().worldDirection(level);
            Vec3 toDir = c.to().worldDirection(level);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(fromPos.lerp(toPos, 0.5)));
            boolean isDc = c.kind() == PedalCableItem.Kind.DC;
            float plugScaleFrom = c.from().isBoard() ? PedalSpec.BOARD_SCALE : 0.85f;
            float plugScaleTo = c.to().isBoard() ? PedalSpec.BOARD_SCALE : 0.85f;

            CableMeshRenderer.drawPlug(pose, solid, fromPos, fromDir, isDc, plugScaleFrom, light);
            CableMeshRenderer.drawPlug(pose, solid, toPos, toDir, isDc, plugScaleTo, light);
            double floorY = Math.min(Math.floor(fromPos.y), Math.floor(toPos.y));
            float radius = isDc ? 0.008f : 0.014f;
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    fromPos.add(fromDir.scale(0.08 * plugScaleFrom)), fromDir,
                    toPos.add(toDir.scale(0.08 * plugScaleTo)), toDir,
                    radius, c.color(), c.kind().maxLength, floorY, light);
        }

        // 2. Floor Waiting Shield Plugs (unplugged guitar cables resting casually beside boards/pedals!)
        Vec3 hoveredWaitingPos = null;
        for (WaitingCable w : snap.waiting()) {
            Vec3 anchorPos = w.anchor().worldPosition(level);
            if (anchorPos == null || anchorPos.distanceToSqr(cam) > 64 * 64) continue;
            Vec3 anchorDir = w.anchor().worldDirection(level);
            Vec3 restPos = w.restPos();
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(restPos));
            float plugScale = w.anchor().isBoard() ? PedalSpec.BOARD_SCALE : 0.85f;
            CableMeshRenderer.drawPlug(pose, solid, anchorPos, anchorDir, false, plugScale, light);

            Vec3 approach = restPos.subtract(anchorPos);
            Vec3 horiz = new Vec3(approach.x, 0, approach.z);
            Vec3 plugDir = horiz.lengthSqr() > 1e-5 ? horiz.normalize() : anchorDir;
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    anchorPos.add(anchorDir.scale(0.08 * plugScale)), anchorDir,
                    restPos.add(0, 0.018, 0), plugDir.scale(-1),
                    0.015f, w.color(), 4.0, Math.floor(restPos.y), light);
            CableMeshRenderer.drawWaitingFloorPlug(pose, solid, restPos, plugDir, w.color(), light);

            if (PedalboardInteraction.hoveredWaiting() != null && PedalboardInteraction.hoveredWaiting().id() == w.id()) {
                hoveredWaitingPos = restPos.add(0, 0.03, 0);
            }
        }

        // 3. LIVE 15m Shield Cables attached to players' held guitars / keytars!
        for (InstrumentLink link : snap.instruments()) {
            Player performer = level.getPlayerByUUID(link.playerId());
            Vec3 anchorPos = link.target().worldPosition(level);
            if (performer == null || anchorPos == null) continue;
            if (performer.position().distanceToSqr(cam) > 64 * 64 && anchorPos.distanceToSqr(cam) > 64 * 64) continue;

            Vec3 jackAtGuitar = guitarJackWorldPos(performer, partial);
            Vec3 anchorDir = link.target().worldDirection(level);
            int light = LevelRenderer.getLightColor(level, performer.blockPosition());
            float plugScale = link.target().isBoard() ? PedalSpec.BOARD_SCALE : 0.85f;

            CableMeshRenderer.drawPlug(pose, solid, anchorPos, anchorDir, false, plugScale, light);
            // Plug inserted into guitar's recessed output jack
            Vec3 downOut = new Vec3(0, -0.75, 0).add(anchorPos.subtract(jackAtGuitar).normalize().scale(0.5)).normalize();
            CableMeshRenderer.drawPlug(pose, solid, jackAtGuitar, downOut, false, 0.65f, light);

            double floorY = Math.min(Math.floor(anchorPos.y), Math.floor(performer.getY(partial)));
            CableMeshRenderer.drawFloorDrapedCable(pose, solid,
                    jackAtGuitar.add(downOut.scale(0.05)), downOut,
                    anchorPos.add(anchorDir.scale(0.08 * plugScale)), anchorDir,
                    0.015f, link.color(), PedalNetworkData.MAX_SHIELD_LENGTH, floorY, light);
        }

        // 4. Emissive pass AFTER all solid world cables (switching buffers closes the previous non-fixed RenderType).
        var hovered = PedalboardInteraction.hoveredJack();
        var pending = PedalboardInteraction.pendingCable();
        if (hoveredWaitingPos != null || hovered != null || (pending != null && mc.player != null)) {
            VertexConsumer em = buffers.getBuffer(Mesh.emissive());
            if (hoveredWaitingPos != null) {
                drawHighlightMarker(pose, em, hoveredWaitingPos, 0.055f, 0x55FF88);
            }
            if (hovered != null) {
                drawHighlightMarker(pose, em, hovered.worldPos(), 0.032f, 0x66EEFF);
            }
            if (pending != null && mc.player != null) {
                Vec3 startPos = pending.start().worldPosition(level);
                if (startPos != null) {
                    Vec3 endPos = hovered != null ? hovered.worldPos()
                            : (mc.hitResult instanceof BlockHitResult hit ? hit.getLocation()
                            : mc.player.getEyePosition(partial).add(mc.player.getLookAngle().scale(2.5)));
                    List<Vec3> previewPts = new ArrayList<>();
                    previewPts.add(startPos);
                    if (pending.start().isBoard() && level.getBlockEntity(pending.start().pos()) instanceof PedalboardBlockEntity board) {
                        for (Waypoint wp : pending.waypoints()) {
                            float y = wp.underBoard() && board.finish().slatted
                                    ? Math.max(0.25f, BoardGeometry.deckY(board.size(), board.finish(), wp.v()) - BoardGeometry.SLAT_THICKNESS - 0.35f)
                                    : BoardGeometry.deckY(board.size(), board.finish(), wp.v()) + 0.22f;
                            previewPts.add(BoardGeometry.boardToWorld(board.getBlockPos(), board.facing(), board.size(), wp.u(), y, wp.v()));
                        }
                    }
                    previewPts.add(endPos);
                    double len = startPos.distanceTo(endPos);
                    CableColor col = len > pending.kind().maxLength ? CableColor.RED : pending.color();
                    CableMeshRenderer.drawSmoothPolyline(pose, em,
                            previewPts, pending.kind() == PedalCableItem.Kind.DC ? 0.006f : 0.011f, col, Mesh.FULL_BRIGHT, 4);
                }
            }
        }

        pose.popPose();
        buffers.endBatch(Mesh.solid());
        buffers.endBatch(Mesh.emissive());
    }

    /** Computes the world-space position of the guitar's recessed output jack (or keytar tail jack) on a player. */
    private static Vec3 guitarJackWorldPos(Player player, float partial) {
        Vec3 base = player.getPosition(partial);
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        double rad = Math.toRadians(bodyYaw);
        double forwardX = -Math.sin(rad), forwardZ = Math.cos(rad);
        double rightX = -Math.cos(rad), rightZ = -Math.sin(rad);
        float crouchDrop = player.isCrouching() ? 0.22f : 0f;
        boolean keytar = WearableInstruments.ready(player);
        // Positioned right at the lower-right Stratocaster boat jack / keytar lower output jack!
        double rightOffset = keytar ? 0.26 : 0.22;
        double forwardOffset = keytar ? 0.28 : 0.30;
        double height = (keytar ? 0.92 : 0.86) * player.getScale() - crouchDrop;
        return new Vec3(
                base.x + rightX * rightOffset + forwardX * forwardOffset,
                base.y + height,
                base.z + rightZ * rightOffset + forwardZ * forwardOffset);
    }

    private static void drawHighlightMarker(PoseStack pose, VertexConsumer em, Vec3 center, float r, int color) {
        Mesh.box(pose, em,
                (float) center.x - r, (float) center.y - r, (float) center.z - r,
                (float) center.x + r, (float) center.y + r, (float) center.z + r,
                color, Mesh.FULL_BRIGHT);
    }

    /** Crisp 3D item renderer for all procedural pedals & portable loaded pedalboards! */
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
