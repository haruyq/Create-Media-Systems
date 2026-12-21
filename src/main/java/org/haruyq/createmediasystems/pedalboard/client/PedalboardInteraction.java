package org.haruyq.createmediasystems.pedalboard.client;

import com.simibubi.create.AllKeys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.client.ControlDrag;
import org.haruyq.createmediasystems.pedalboard.BoardGeometry;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.JackAddress;
import org.haruyq.createmediasystems.pedalboard.PedalBlock;
import org.haruyq.createmediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalItem;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkData;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WaitingCable;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;
import org.haruyq.createmediasystems.pedalboard.PedalboardPackets;
import org.jetbrains.annotations.Nullable;

/**
 * Complete diegetic in-world controller for pedalboards, floor pedals, cables, and instruments:
 * - Holding PedalItem over a board: translucent ghost preview, Sneak+Scroll 15° rotation (Ctrl+Sneak+Scroll 5°),
 *   Ctrl+Left-Click toggles under-mount on slatted boards, Right-Click places.
 * - Holding PedalCableItem: highlights jacks, click jack -> optional board waypoints / slat-gap under-routing -> click target jack
 *   (or click floor to drop a Waiting Shield Plug).
 * - Holding Guitar/Keytar: click Waiting Shield Plug or AUDIO_IN jack to snap the 15m shield straight into your instrument.
 * - Empty hand: ControlDrag any knob (floor or board), click to stomp, Shift+Right-Click jack to unplug or pedal to unmount.
 */
public final class PedalboardInteraction {
    public record PlacementPreview(BlockPos boardRoot, PedalSpec spec, float u, float v, float yawDeg,
                                   boolean under, BoardGeometry.PlacementCheck check) {
    }

    public record PendingCable(PedalCableItem.Kind kind, CableColor color, boolean mainHand,
                               JackAddress start, List<Waypoint> waypoints) {
    }

    public record AimedJack(JackAddress address, Vec3 worldPos, Component label) {
    }

    private static float previewYaw = 0f;
    private static boolean previewUnder = false;
    private static boolean prevCtrlDown = false;

    @Nullable
    private static PlacementPreview activePreview;
    @Nullable
    private static PendingCable pendingCable;
    @Nullable
    private static AimedJack hoveredJack;
    @Nullable
    private static WaitingCable hoveredWaiting;

    private PedalboardInteraction() {
    }

    public static void register() {
        ControlDrag.onUse(PedalboardInteraction::onRightClick);
        NeoForge.EVENT_BUS.addListener(PedalboardInteraction::onScroll);
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick());
    }

    public static void clear() {
        activePreview = null;
        pendingCable = null;
        hoveredJack = null;
        hoveredWaiting = null;
        previewUnder = false;
    }

    @Nullable
    public static PlacementPreview preview() {
        return activePreview;
    }

    @Nullable
    public static PendingCable pendingCable() {
        return pendingCable;
    }

    @Nullable
    public static AimedJack hoveredJack() {
        return hoveredJack;
    }

    @Nullable
    public static WaitingCable hoveredWaiting() {
        return hoveredWaiting;
    }

    private static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || activePreview == null) return;
        if (!mc.player.isShiftKeyDown()) return;
        double delta = event.getScrollDeltaY();
        if (delta == 0) return;
        float step = AllKeys.ctrlDown() ? 5f : 15f;
        previewYaw = BoardGeometry.normalizeYaw(previewYaw + (delta > 0 ? step : -step));
        event.setCanceled(true);
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        activePreview = null;
        hoveredJack = null;
        hoveredWaiting = null;
        if (mc.level == null || mc.player == null || mc.screen != null || mc.player.isSpectator()) {
            prevCtrlDown = false;
            return;
        }
        Player player = mc.player;
        ItemStack main = player.getMainHandItem();

        // Clear pending cable if player switched away from that cable kind.
        if (pendingCable != null) {
            ItemStack activeStack = pendingCable.mainHand ? main : player.getOffhandItem();
            if (!(activeStack.getItem() instanceof PedalCableItem cable) || cable.kind != pendingCable.kind) {
                pendingCable = null;
            }
        }

        // Toggle underside mount mode with a clean Ctrl tap while previewing an under-mountable unit (e.g. Power Supply).
        boolean ctrlDown = AllKeys.ctrlDown();
        boolean ctrlTapped = ctrlDown && !prevCtrlDown;
        prevCtrlDown = ctrlDown;

        // 1. Holding PedalItem aimed at a Pedalboard -> compute live ghost preview!
        if (main.getItem() instanceof PedalItem pedalItem) {
            PedalSpec spec = pedalItem.spec();
            if (spec != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                BlockState state = mc.level.getBlockState(hit.getBlockPos());
                if (state.getBlock() instanceof PedalboardBlock) {
                    BlockPos root = PedalboardBlock.root(hit.getBlockPos(), state);
                    if (mc.level.getBlockEntity(root) instanceof PedalboardBlockEntity board) {
                        if (ctrlTapped && spec.underMountable && board.finish().slatted) {
                            previewUnder = !previewUnder;
                        }
                        boolean useUnder = previewUnder && spec.underMountable && board.finish().slatted;
                        var look = ControlDrag.look(root);
                        Vec3 hitBoard = BoardGeometry.raycastDeck(root, board.facing(), board.size(), board.finish(),
                                look.eye(), look.along(), useUnder ? -0.6f : 0f);
                        if (hitBoard != null) {
                            float u = BoardGeometry.snap((float) hitBoard.x);
                            float v = BoardGeometry.snap((float) hitBoard.z);
                            var check = BoardGeometry.validatePlacement(board.size(), board.finish(),
                                    board.pedals(), board.cables(), spec, u, v, previewYaw, useUnder);
                            activePreview = new PlacementPreview(root, spec, u, v, previewYaw, useUnder, check);
                            showPreviewHud(mc, activePreview, spec.underMountable && board.finish().slatted);
                        }
                    }
                }
            }
            return;
        }

        // 2. Holding CableItem -> find aimed jack (board, floor pedal, mixer channel, or speaker)!
        if (main.getItem() instanceof PedalCableItem cableItem) {
            hoveredJack = findAimedJack(mc, cableItem.kind);
            if (hoveredJack != null) {
                mc.gui.setOverlayMessage(hoveredJack.label(), false);
            } else if (pendingCable != null) {
                mc.gui.setOverlayMessage(Component.translatable(
                        pendingCable.kind == PedalCableItem.Kind.SHIELD
                                ? "pedalboard.create_media_systems.routing.shield"
                                : "pedalboard.create_media_systems.routing.patch",
                        pendingCable.waypoints.size()), false);
            }
            return;
        }

        // 3. Holding Guitar / Keytar -> check if aiming at a Waiting Shield Plug on the floor or an AUDIO_IN jack!
        if (PedalNetworkData.isShieldInstrument(main)) {
            hoveredWaiting = findAimedWaitingPlug(mc);
            if (hoveredWaiting != null) {
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.hint.plug_waiting"), false);
                return;
            }
            hoveredJack = findAimedJack(mc, PedalCableItem.Kind.SHIELD);
            if (hoveredJack != null && hoveredJack.address().resolveKind(mc.level) == PedalSpec.JackKind.AUDIO_IN) {
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.hint.plug_jack",
                        hoveredJack.label()), false);
            }
            return;
        }

        // 4. Empty hand -> hover hint for occupied jacks (Shift+Right-click unplug) or knobs.
        if (main.isEmpty() && player.getOffhandItem().isEmpty() && ControlDrag.held() == null) {
            AimedJack jack = findAimedJack(mc, null);
            if (jack != null && isJackOccupied(mc.level, jack.address())) {
                hoveredJack = jack;
                if (player.isShiftKeyDown()) {
                    mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.hint.unplug",
                            jack.label()), false);
                }
            }
        }
    }

    private static void showPreviewHud(Minecraft mc, PlacementPreview p, boolean canUnder) {
        Component msg;
        if (p.check().valid()) {
            String key = p.under() ? "pedalboard.create_media_systems.preview.under"
                    : canUnder ? "pedalboard.create_media_systems.preview.can_under"
                    : "pedalboard.create_media_systems.preview.valid";
            msg = Component.translatable(key, Math.round(p.yawDeg()));
        } else {
            String errKey = switch (p.check().status()) {
                case OUT_OF_BOUNDS -> "pedalboard.create_media_systems.preview.out_of_bounds";
                case OVERLAPS_PEDAL -> "pedalboard.create_media_systems.preview.overlap";
                case BLOCKS_JACK_PLUG -> "pedalboard.create_media_systems.preview.blocks_plug";
                case NEEDS_SLATTED_BOARD -> "pedalboard.create_media_systems.preview.needs_slatted";
                case NO_UNDER_CLEARANCE -> "pedalboard.create_media_systems.preview.no_under_room";
                default -> "pedalboard.create_media_systems.preview.overlap";
            };
            msg = Component.translatable(errKey).withStyle(ChatFormatting.RED);
        }
        mc.gui.setOverlayMessage(msg, false);
    }

    private static boolean onRightClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.player.isSpectator()) return false;
        Player player = mc.player;
        ItemStack main = player.getMainHandItem();

        // 1. Placing a PedalItem onto a Pedalboard via live ghost preview!
        if (main.getItem() instanceof PedalItem && activePreview != null) {
            if (activePreview.check().valid()) {
                PacketDistributor.sendToServer(new PedalboardPackets.MountPedal(
                        activePreview.boardRoot(), true,
                        activePreview.u(), activePreview.v(), activePreview.yawDeg(), activePreview.under()));
            }
            return true;
        }

        // 2. Cable item wiring (Shield / Patch / DC)
        if (main.getItem() instanceof PedalCableItem cableItem) {
            return handleCableClick(mc, player, main, cableItem);
        }

        // 3. Holding Guitar / Keytar -> click waiting shield plug or AUDIO_IN jack to snap in!
        if (PedalNetworkData.isShieldInstrument(main)) {
            if (hoveredWaiting != null) {
                PacketDistributor.sendToServer(new PedalboardPackets.PlugInstrument(
                        hoveredWaiting.anchor(), hoveredWaiting.restPos()));
                return true;
            }
            if (hoveredJack != null && hoveredJack.address().resolveKind(mc.level) == PedalSpec.JackKind.AUDIO_IN) {
                Vec3 dir = hoveredJack.address().worldDirection(mc.level);
                Vec3 rest = hoveredJack.worldPos().add(dir.x * 0.45, 0, dir.z * 0.45);
                rest = new Vec3(rest.x, Math.floor(hoveredJack.worldPos().y), rest.z);
                PacketDistributor.sendToServer(new PedalboardPackets.PlugInstrument(hoveredJack.address(), rest));
                return true;
            }
            return false;
        }

        // 4. Empty-hand direct interaction with Floor Pedals AND Pedalboards (knobs, stomps, unplug, unmount)!
        if (!main.isEmpty() || !player.getOffhandItem().isEmpty()) return false;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return false;

        // Shift + Right-click an occupied jack or floor waiting plug -> unplug and return cable!
        if (player.isShiftKeyDown()) {
            WaitingCable waiting = findAimedWaitingPlug(mc);
            if (waiting != null) {
                PacketDistributor.sendToServer(new PedalboardPackets.DisconnectJack(waiting.anchor()));
                return true;
            }
            AimedJack jack = findAimedJack(mc, null);
            if (jack != null && isJackOccupied(mc.level, jack.address())) {
                PacketDistributor.sendToServer(new PedalboardPackets.DisconnectJack(jack.address()));
                return true;
            }
        }

        BlockPos hitPos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(hitPos);

        // Floor 1.0x PedalBlock knob drag
        if (state.getBlock() instanceof PedalBlock && mc.level.getBlockEntity(hitPos) instanceof PedalBlockEntity pedal) {
            PedalSpec spec = pedal.spec();
            if (spec == null || spec.controls.isEmpty()) return false;
            var look = ControlDrag.look(hitPos);
            var aimed = state.getShape(mc.level, hitPos).clip(look.eye(),
                    look.eye().add(look.along().scale(player.blockInteractionRange() + .2)), hitPos);
            if (aimed == null) return false;
            Vec3 local = PedalSpec.floorModelPoint(hitPos, state.getValue(PedalBlock.FACING), aimed.getLocation());
            PedalSpec.ControlSpec control = spec.controlAt(local);
            if (control == null) return false;
            if (mc.options.keyShift.isDown()) control = spec.controls.get(control.outerPartner());
            var drag = new KnobDrag(hitPos, -1, spec, control, pedal.pedalState().value(control.index()), heading(look));
            ControlDrag.hold(drag);
            drag.readout(pedal.pedalState().value(control.index()));
            return true;
        }

        // Pedalboard mounted pedal knob drag / stomp / Shift+unmount
        if (state.getBlock() instanceof PedalboardBlock) {
            BlockPos root = PedalboardBlock.root(hitPos, state);
            if (!(mc.level.getBlockEntity(root) instanceof PedalboardBlockEntity board)) return false;
            var look = ControlDrag.look(root);
            var hitUnit = raycastMountedPedal(board, look);
            if (hitUnit == null) return false;

            MountedPedal unit = hitUnit.pedal;
            PedalSpec spec = hitUnit.spec;

            // Shift + Right-click on a mounted pedal -> unmount it back into inventory!
            if (player.isShiftKeyDown() && hitUnit.control == null) {
                PacketDistributor.sendToServer(new PedalboardPackets.UnmountPedal(root, unit.unitId()));
                return true;
            }

            // Knob drag on a mounted pedal!
            if (hitUnit.control != null) {
                PedalSpec.ControlSpec ctrl = hitUnit.control;
                if (mc.options.keyShift.isDown()) ctrl = spec.controls.get(ctrl.outerPartner());
                int initial = unit.state().value(ctrl.index());
                var drag = new KnobDrag(root, unit.unitId(), spec, ctrl, initial, heading(look));
                ControlDrag.hold(drag);
                drag.readout(initial);
                return true;
            }

            // Normal right-click on pedal body / footswitch -> stomp bypass toggle!
            if (spec.hasFootSwitch()) {
                PacketDistributor.sendToServer(new PedalboardPackets.ToggleBoardStomp(root, unit.unitId()));
                return true;
            }
        }
        return false;
    }

    private static boolean handleCableClick(Minecraft mc, Player player, ItemStack stack, PedalCableItem cableItem) {
        // Shift + Right-click in air cancels pending routing.
        if (pendingCable != null && player.isShiftKeyDown() && hoveredJack == null
                && !(mc.hitResult instanceof BlockHitResult hit && mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof PedalboardBlock)) {
            pendingCable = null;
            mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.routing.cancelled"), false);
            return true;
        }

        AimedJack target = findAimedJack(mc, cableItem.kind);

        // No pending cable yet -> start routing from aimed jack!
        if (pendingCable == null) {
            if (target == null) return false;
            if (isJackOccupied(mc.level, target.address())) {
                if (player.isShiftKeyDown()) {
                    PacketDistributor.sendToServer(new PedalboardPackets.DisconnectJack(target.address()));
                } else {
                    mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.jack_occupied")
                            .withStyle(ChatFormatting.RED), false);
                }
                return true;
            }
            pendingCable = new PendingCable(cableItem.kind, PedalCableItem.colorOf(stack), true,
                    target.address(), new ArrayList<>());
            mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.routing.started",
                    target.label()), false);
            return true;
        }

        // Clicking a second jack -> finish cable connection!
        if (target != null) {
            if (target.address().equals(pendingCable.start)) {
                pendingCable = null;
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.routing.cancelled"), false);
                return true;
            }
            var kindA = pendingCable.start.resolveKind(mc.level);
            var kindB = target.address().resolveKind(mc.level);
            if (kindA == null || kindB == null || !kindA.compatibleWith(kindB)) {
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.incompatible_jacks")
                        .withStyle(ChatFormatting.RED), false);
                return true;
            }
            if (pendingCable.kind != PedalCableItem.Kind.SHIELD
                    && pendingCable.start.isBoard() && target.address().isBoard()
                    && pendingCable.start.pos().equals(target.address().pos())) {
                PacketDistributor.sendToServer(new PedalboardPackets.ConnectBoardCable(
                        pendingCable.start.pos(), pendingCable.mainHand,
                        pendingCable.start.unitId(), pendingCable.start.jackName(),
                        target.address().unitId(), target.address().jackName(),
                        List.copyOf(pendingCable.waypoints)));
            } else {
                PacketDistributor.sendToServer(new PedalboardPackets.ConnectWorldCable(
                        pendingCable.mainHand, pendingCable.start, target.address()));
            }
            pendingCable = null;
            return true;
        }

        // Clicking empty board surface while routing internal Patch/DC -> drop a Waypoint (or under-slat dive)!
        if (pendingCable.kind != PedalCableItem.Kind.SHIELD && pendingCable.start.isBoard()
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = mc.level.getBlockState(hit.getBlockPos());
            if (state.getBlock() instanceof PedalboardBlock) {
                BlockPos root = PedalboardBlock.root(hit.getBlockPos(), state);
                if (root.equals(pendingCable.start.pos())
                        && mc.level.getBlockEntity(root) instanceof PedalboardBlockEntity board) {
                    var look = ControlDrag.look(root);
                    Vec3 pt = BoardGeometry.raycastDeck(root, board.facing(), board.size(), board.finish(),
                            look.eye(), look.along(), 0f);
                    if (pt != null && pendingCable.waypoints.size() < 12) {
                        float u = Math.clamp(BoardGeometry.snap((float) pt.x), 0.4f, board.size().widthPx() - 0.4f);
                        float v = Math.clamp(BoardGeometry.snap((float) pt.z), 0.4f, board.size().depthPx() - 0.4f);
                        boolean under = board.finish().slatted && (player.isShiftKeyDown()
                                || BoardGeometry.isInSlatGap(board.size(), board.finish(), v));
                        pendingCable.waypoints.add(new Waypoint(u, v, under));
                        mc.gui.setOverlayMessage(Component.translatable(
                                under ? "pedalboard.create_media_systems.routing.waypoint_under"
                                        : "pedalboard.create_media_systems.routing.waypoint_top",
                                pendingCable.waypoints.size()), false);
                        return true;
                    }
                }
            }
        }

        // Clicking floor while routing a Shield cable from an AUDIO_IN jack -> rest plug on floor as Waiting Shield!
        if (pendingCable.kind == PedalCableItem.Kind.SHIELD
                && pendingCable.start.resolveKind(mc.level) == PedalSpec.JackKind.AUDIO_IN
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            Vec3 restPos = hit.getLocation();
            Vec3 anchorPos = pendingCable.start.worldPosition(mc.level);
            if (anchorPos != null && anchorPos.distanceTo(restPos) <= 3.8) {
                PacketDistributor.sendToServer(new PedalboardPackets.PlaceWaitingShield(
                        pendingCable.mainHand, pendingCable.start, restPos));
                pendingCable = null;
                return true;
            }
        }
        return false;
    }

    private record MountedHit(MountedPedal pedal, PedalSpec spec, @Nullable PedalSpec.ControlSpec control, double dist) {
    }

    @Nullable
    private static MountedHit raycastMountedPedal(PedalboardBlockEntity board, ControlDrag.Look look) {
        Vec3 eye = look.eye();
        Vec3 dir = look.along().normalize();
        MountedHit best = null;
        for (MountedPedal unit : board.pedals()) {
            PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
            if (spec == null) continue;
            // Sample along ray close to pedal's deck height & control height.
            float extraY = unit.layer() == org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer.ON_RISER
                    ? 2.3f * PedalSpec.BOARD_SCALE
                    : unit.layer() == org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer.UNDER
                    ? -BoardGeometry.SLAT_THICKNESS - spec.height * PedalSpec.BOARD_SCALE * 0.5f : 0f;
            // First check knob plane (top of knobs), then pedal top plane, then base plane.
            float[] heights = {spec.height * PedalSpec.BOARD_SCALE + 0.65f, spec.height * PedalSpec.BOARD_SCALE * 0.55f, 0.25f};
            for (float h : heights) {
                Vec3 boardPt = BoardGeometry.raycastDeck(board.getBlockPos(), board.facing(), board.size(), board.finish(),
                        eye, dir, extraY + h);
                if (boardPt == null) continue;
                Vec3 local = BoardGeometry.boardToPedalLocal(board.size(), board.finish(), board.pedals(), unit, boardPt);
                double dist = BoardGeometry.boardToWorld(board.getBlockPos(), board.facing(), board.size(),
                        (float) boardPt.x, (float) boardPt.y, (float) boardPt.z).distanceTo(eye);
                PedalSpec.ControlSpec ctrl = spec.controlAt(local);
                if (ctrl != null) {
                    if (best == null || best.control == null || dist < best.dist) {
                        best = new MountedHit(unit, spec, ctrl, dist);
                    }
                    break;
                }
                if (local.x >= spec.minX - 0.3 && local.x <= spec.maxX + 0.3
                        && local.z >= spec.minZ - 0.3 && local.z <= spec.maxZ + 0.3) {
                    if (best == null || (best.control == null && dist < best.dist)) {
                        best = new MountedHit(unit, spec, null, dist);
                    }
                }
            }
        }
        return best;
    }

    @Nullable
    private static AimedJack findAimedJack(Minecraft mc, @Nullable PedalCableItem.Kind filterKind) {
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return null;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;

        BlockPos hitPos = hit.getBlockPos();
        BlockState state = level.getBlockState(hitPos);
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();

        // 1. Pedalboard: find closest jack on any mounted pedal near the look ray!
        if (state.getBlock() instanceof PedalboardBlock) {
            BlockPos root = PedalboardBlock.root(hitPos, state);
            if (level.getBlockEntity(root) instanceof PedalboardBlockEntity board) {
                AimedJack best = null;
                double bestPerpSq = 0.095 * 0.095; // ~1.5px forgiving jack ray radius in world units
                for (MountedPedal unit : board.pedals()) {
                    PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                    if (spec == null) continue;
                    for (PedalSpec.JackSpec jack : spec.jacks) {
                        if (!matchesCableKind(jack.kind(), filterKind)) continue;
                        Vec3 wp = BoardGeometry.mountedJackWorld(root, board.facing(), board.size(), board.finish(),
                                board.pedals(), unit, jack);
                        double perpSq = rayPointDistSq(eye, dir, wp);
                        if (perpSq < bestPerpSq) {
                            bestPerpSq = perpSq;
                            Component label = spec.displayName().copy().append(" · ").append(jack.label());
                            best = new AimedJack(JackAddress.board(root, unit.unitId(), jack.name()), wp, label);
                        }
                    }
                }
                return best;
            }
        }

        // 2. Floor 1.0x PedalBlock
        if (state.getBlock() instanceof PedalBlock && level.getBlockEntity(hitPos) instanceof PedalBlockEntity pedal) {
            PedalSpec spec = pedal.spec();
            if (spec != null) {
                Direction front = state.getValue(PedalBlock.FACING);
                AimedJack best = null;
                double bestPerpSq = 0.16 * 0.16;
                for (PedalSpec.JackSpec jack : spec.jacks) {
                    if (!matchesCableKind(jack.kind(), filterKind)) continue;
                    Vec3 wp = PedalSpec.floorWorldPoint(hitPos, front, jack.position());
                    double perpSq = rayPointDistSq(eye, dir, wp);
                    if (perpSq < bestPerpSq) {
                        bestPerpSq = perpSq;
                        Component label = spec.displayName().copy().append(" · ").append(jack.label());
                        best = new AimedJack(JackAddress.floor(hitPos, jack.name()), wp, label);
                    }
                }
                return best;
            }
        }

        // 3. LineMixerBlock channel (Shield Cable only!)
        if ((filterKind == null || filterKind == PedalCableItem.Kind.SHIELD) && state.is(AudioFeature.LINE_MIXER.get())) {
            BlockPos root = LineMixerBlock.root(hitPos, state);
            if (level.getBlockEntity(root) instanceof LineMixerBlock.Entity mixer) {
                Vec3 local = LineMixerBlock.panel(state.getValue(LineMixerBlock.FACING),
                        hit.getLocation().subtract(Vec3.atLowerCornerOf(root)));
                boolean ext = mixer.extension();
                int ch = Mth.floor((local.x - (ext ? 2f : 1f)) / 4f);
                if (ch >= 0 && ch < mixer.channels()) {
                    JackAddress addr = JackAddress.mixerChannel(root, ch);
                    Vec3 wp = addr.worldPosition(level);
                    if (wp != null) {
                        return new AimedJack(addr, wp,
                                Component.translatable("block.create_media_systems.line_mixer")
                                        .append(" · CH" + (mixer.firstChannel() + ch + 1)));
                    }
                }
            }
        }

        // 4. SpeakerBlock (Shield Cable only!)
        if ((filterKind == null || filterKind == PedalCableItem.Kind.SHIELD)
                && level.getBlockEntity(hitPos) instanceof SpeakerBlock.Entity) {
            JackAddress addr = JackAddress.speaker(hitPos);
            Vec3 wp = addr.worldPosition(level);
            if (wp != null) {
                return new AimedJack(addr, wp, state.getBlock().getName().copy().append(" · IN"));
            }
        }
        return null;
    }

    @Nullable
    private static WaitingCable findAimedWaitingPlug(Minecraft mc) {
        Player player = mc.player;
        if (player == null) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();
        WaitingCable best = null;
        double bestDistSq = 0.22 * 0.22;
        for (WaitingCable w : PedalClientState.snapshot().waiting()) {
            if (w.restPos().distanceTo(eye) > player.blockInteractionRange() + 0.5) continue;
            double perpSq = rayPointDistSq(eye, dir, w.restPos().add(0, 0.03, 0));
            if (perpSq < bestDistSq) {
                bestDistSq = perpSq;
                best = w;
            }
        }
        return best;
    }

    private static boolean matchesCableKind(PedalSpec.JackKind jackKind, @Nullable PedalCableItem.Kind cableKind) {
        if (cableKind == null) return true;
        return cableKind == PedalCableItem.Kind.DC ? jackKind.isDc() : jackKind.isAudio();
    }

    private static boolean isJackOccupied(Level level, JackAddress addr) {
        if (PedalClientState.snapshot().isJackOccupiedExternally(addr)) return true;
        if (addr.isBoard() && level.getBlockEntity(addr.pos()) instanceof PedalboardBlockEntity board) {
            return board.isJackOccupiedInternally(addr.unitId(), addr.jackName());
        }
        return false;
    }

    private static double rayPointDistSq(Vec3 eye, Vec3 unitDir, Vec3 point) {
        Vec3 v = point.subtract(eye);
        double t = v.dot(unitDir);
        if (t < 0 || t > 6.0) return Double.POSITIVE_INFINITY;
        return v.subtract(unitDir.scale(t)).lengthSqr();
    }

    private static float heading(ControlDrag.Look look) {
        Vec3 dir = look.along();
        return (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
    }

    /** Unified ControlDrag knob handler for BOTH floor pedals (unitId=-1) and mounted board pedals (unitId>=0). */
    private static final class KnobDrag implements ControlDrag.Held {
        private final BlockPos pos;
        private final int unitId;
        private final PedalSpec spec;
        private final PedalSpec.ControlSpec control;
        private final int initial;
        private final float startHeading;
        private int current;

        KnobDrag(BlockPos pos, int unitId, PedalSpec spec, PedalSpec.ControlSpec control, int initial, float startHeading) {
            this.pos = pos.immutable();
            this.unitId = unitId;
            this.spec = spec;
            this.control = control;
            this.initial = this.current = initial;
            this.startHeading = startHeading;
        }

        @Override
        public BlockPos pos() {
            return pos;
        }

        @Override
        public void drag(ControlDrag.Look look) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            int next = control.clamp(Math.round(initial + 2.3f * Mth.wrapDegrees(heading(look) - startHeading)));
            if (next != current) {
                current = next;
                applyLocally(mc.level, next);
            }
            readout(current);
        }

        private void applyLocally(Level level, int value) {
            if (unitId < 0 && level.getBlockEntity(pos) instanceof PedalBlockEntity pedal) {
                pedal.setControl(control.index(), value);
            } else if (unitId >= 0 && level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                board.setControl(unitId, control.index(), value);
            }
        }

        void readout(int value) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(spec.controlLabel(control).copy()
                        .append("  " + control.readout().apply(value)), true);
            }
        }

        @Override
        public void release(boolean gone) {
            if (!gone && current != initial) {
                PacketDistributor.sendToServer(new PedalboardPackets.SetPedalControl(pos, unitId, control.index(), current));
            }
        }
    }
}
