package org.haruyq.createmediasystems.pedalboard.client;

import com.simibubi.create.AllKeys;
import java.util.ArrayList;
import java.util.List;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.client.ControlDrag;
import org.haruyq.createmediasystems.client.Quill;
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
 * Diegetic in-world controller for pedalboards, floor pedals, cables, and electric instruments:
 * - Holding PedalItem over a board: translucent ghost preview, Sneak+Scroll 15° rotation (Ctrl+Sneak+Scroll 5°),
 *   Ctrl tap toggles under-mount on slatted boards, Right-Click places.
 * - Holding PedalCableItem: highlights ALL connectable ports nearby (color-coded IN/OUT/DC), click jack ->
 *   optional board waypoints / slat-gap under-routing -> click target jack (or floor for Waiting Shield Plug).
 * - Holding Guitar/Keytar: highlights all connectable AUDIO_IN ports & Waiting Shield Plugs; right-click to
 *   plug the 15m shield directly into your instrument without opening the keyboard UI.
 * - Empty hand: ControlDrag any knob (floor or board), click to stomp, Shift+Right-Click jack to unplug or pedal to unmount.
 */
public final class PedalboardInteraction {
    public record PlacementPreview(BlockPos boardRoot, PedalSpec spec, float u, float v, float yawDeg,
                                   boolean under, BoardGeometry.PlacementCheck check) {
    }

    public record PendingCable(PedalCableItem.Kind kind, CableColor color, boolean mainHand,
                               JackAddress start, List<Waypoint> waypoints) {
    }

    public record AimedJack(JackAddress address, Vec3 worldPos, Vec3 worldDir, PedalSpec.JackKind kind,
                            Component label, String shortTag) {
    }

    /** Visual beacon for a connectable (or unplug-able) jack shown in-world while holding cables/instruments. */
    public record VisibleJack(JackAddress address, Vec3 worldPos, Vec3 worldDir, PedalSpec.JackKind kind,
                              int color, boolean emphasized, String shortTag, boolean hovered) {
    }

    private record GuitarTarget(@Nullable WaitingCable waiting, @Nullable AimedJack jack, boolean occupiedBlocked) {
        boolean connectable() {
            return waiting != null || (jack != null && !occupiedBlocked);
        }
    }

    private static final Object HOVERED_JACK_OUTLINE = new Object();
    private static final Object START_JACK_OUTLINE = new Object();
    private static final Object PORT_OUTLINE = new Object();
    private static final Object WAITING_OUTLINE = new Object();

    private static final int COLOR_AUDIO_IN = 0x5CC8E8;
    private static final int COLOR_AUDIO_OUT = 0xF0A030;
    private static final int COLOR_DC_OUT = Quill.PICKED;
    private static final int COLOR_DC_IN = Quill.PICKED;
    private static final int COLOR_COMPATIBLE = Quill.SETTING;
    private static final int COLOR_START = Quill.PICKED;
    private static final int COLOR_UNPLUG = 0xE85050;
    private static final int COLOR_GUITAR_IN = Quill.SETTING;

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
    private static List<VisibleJack> visibleJacks = List.of();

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
        visibleJacks = List.of();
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

    public static List<VisibleJack> visibleJacks() {
        return visibleJacks;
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
        visibleJacks = List.of();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.player.isSpectator()) {
            prevCtrlDown = false;
            return;
        }
        Player player = mc.player;
        ItemStack main = player.getMainHandItem();

        if (pendingCable != null) {
            ItemStack activeStack = pendingCable.mainHand ? main : player.getOffhandItem();
            if (!(activeStack.getItem() instanceof PedalCableItem cable) || cable.kind != pendingCable.kind) {
                pendingCable = null;
            }
        }

        boolean ctrlDown = AllKeys.ctrlDown();
        boolean ctrlTapped = ctrlDown && !prevCtrlDown;
        prevCtrlDown = ctrlDown;

        // 1. Holding PedalItem aimed at a Pedalboard -> live ghost preview!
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

        // 2. Holding CableItem -> outline connectable ports via Create Outliner + clean hotbar status!
        if (main.getItem() instanceof PedalCableItem cableItem) {
            PedalSpec.JackKind targetKind = pendingCable != null ? compatiblePartner(pendingCable.start.resolveKind(mc.level)) : null;
            boolean sneaking = player.isShiftKeyDown();
            hoveredJack = findAimedJack(mc, cableItem.kind, targetKind, !sneaking && pendingCable != null, false);
            if (hoveredJack == null && sneaking) {
                hoveredJack = findAimedJack(mc, cableItem.kind, null, false, false);
            }
            visibleJacks = collectVisibleCableJacks(mc.level, player, cableItem.kind, pendingCable, sneaking, hoveredJack);
            showJackOutlines(mc.level, visibleJacks, pendingCable);
            if (hoveredJack != null) {
                if (sneaking && isJackOccupied(mc.level, hoveredJack.address())) {
                    player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.hint.unplug",
                            hoveredJack.label()), true);
                } else {
                    player.displayClientMessage(hoveredJack.label(), true);
                }
            } else if (pendingCable != null) {
                player.displayClientMessage(Component.translatable(
                        pendingCable.kind == PedalCableItem.Kind.SHIELD
                                ? "pedalboard.create_media_systems.routing.shield"
                                : "pedalboard.create_media_systems.routing.patch",
                        pendingCable.waypoints.size()), true);
            }
            return;
        }

        // 3. Holding Electric Guitar / Keytar -> outline connectable AUDIO_IN ports & Waiting Shield Plugs via Create Outliner!
        if (PedalNetworkData.isShieldInstrument(main)) {
            GuitarTarget target = findGuitarTarget(mc);
            hoveredWaiting = target.waiting();
            hoveredJack = target.jack();
            visibleJacks = collectVisibleGuitarJacks(mc.level, player, hoveredJack);
            showJackOutlines(mc.level, visibleJacks, null);
            showWaitingOutlines(mc.level, player, hoveredWaiting);
            if (hoveredWaiting != null) {
                player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.hint.plug_waiting"), true);
            } else if (hoveredJack != null) {
                if (target.occupiedBlocked()) {
                    player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.jack_occupied")
                            .withStyle(ChatFormatting.RED), true);
                } else {
                    player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.hint.plug_jack",
                            hoveredJack.label()), true);
                }
            }
            return;
        }

        // 4. Empty hand -> when sneaking, outline occupied jacks & waiting plugs via Create Outliner for easy unplugging!
        if (main.isEmpty() && player.getOffhandItem().isEmpty() && ControlDrag.held() == null) {
            if (player.isShiftKeyDown()) {
                AimedJack jack = findAimedJack(mc, null, null, false, false);
                if (jack != null && isJackOccupied(mc.level, jack.address())) {
                    hoveredJack = jack;
                    player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.hint.unplug",
                            jack.label()), true);
                }
                visibleJacks = collectOccupiedJacks(mc.level, player, hoveredJack);
                showJackOutlines(mc.level, visibleJacks, null);
            }
        }
    }

    /** Renders crisp Create-style Outliner wireframes (like the Tuning Wrench) on connectable ports without obstructing view. */
    private static void showJackOutlines(Level level, List<VisibleJack> jacks, @Nullable PendingCable pending) {
        for (VisibleJack j : jacks) {
            boolean isStart = pending != null && j.address().equals(pending.start);
            double half = jackOutlineHalf(j.address(), j.hovered() || isStart);
            Vec3 center = j.worldPos().add(j.worldDir().scale(j.address().isBoard() ? 0.010 : 0.025));
            AABB box = new AABB(
                    center.x - half, center.y - half, center.z - half,
                    center.x + half, center.y + half, center.z + half);
            Object slot = j.hovered() ? HOVERED_JACK_OUTLINE
                    : isStart ? START_JACK_OUTLINE
                    : List.of(PORT_OUTLINE, j.address());
            float width = j.address().isBoard()
                    ? (j.hovered() || isStart ? 1f / 64f : 1f / 128f)
                    : (j.hovered() || isStart ? 1f / 48f : 1f / 80f);
            if (j.address().isSpeaker() && j.hovered()) {
                var spShape = level.getBlockState(j.address().pos()).getShape(level, j.address().pos());
                AABB spBox = spShape.isEmpty() ? new AABB(j.address().pos())
                        : spShape.bounds().move(j.address().pos());
                Outliner.getInstance().showAABB(HOVERED_JACK_OUTLINE, SableCompat.toWorld(level, spBox))
                        .colored(j.color()).lineWidth(1f / 32f);
                continue;
            }
            Outliner.getInstance().showAABB(slot, SableCompat.toWorld(level, box))
                    .colored(j.color()).lineWidth(width);
        }
    }

    private static void showWaitingOutlines(Level level, Player player, @Nullable WaitingCable hovered) {
        Vec3 eye = player.getEyePosition();
        for (WaitingCable w : PedalClientState.snapshot().waiting()) {
            if (w.restPos().distanceToSqr(eye) > 64.0) continue;
            boolean isHovered = hovered != null && hovered.id() == w.id();
            double half = isHovered ? 0.085 : 0.065;
            Vec3 c = w.restPos().add(0, 0.03, 0);
            AABB box = new AABB(c.x - half, c.y - 0.03, c.z - half, c.x + half, c.y + 0.04, c.z + half);
            Object slot = isHovered ? HOVERED_JACK_OUTLINE : List.of(WAITING_OUTLINE, w.id());
            Outliner.getInstance().showAABB(slot, SableCompat.toWorld(level, box))
                    .colored(Quill.SETTING).lineWidth(isHovered ? 1f / 48f : 1f / 80f);
        }
    }

    private static double jackOutlineHalf(JackAddress addr, boolean enlarged) {
        if (addr.isBoard()) return enlarged ? 0.024 : 0.015;
        if (addr.isSpeaker()) return enlarged ? 0.12 : 0.09;
        if (addr.mixerChannelIndex() >= 0) return enlarged ? 0.085 : 0.065;
        return enlarged ? 0.060 : 0.042;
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

        // 3. Holding Electric Guitar / Keytar -> click Waiting Shield Plug, AUDIO_IN jack, or pedal with free IN!
        if (PedalNetworkData.isShieldInstrument(main)) {
            if (player.isShiftKeyDown() && PedalClientState.snapshot().instrumentOf(player.getUUID()) != null) {
                PacketDistributor.sendToServer(new PedalboardPackets.UnplugInstrument());
                return true;
            }
            // Recompute target live on click so it is NEVER stale and NEVER accidentally opens the keyboard UI!
            GuitarTarget target = findGuitarTarget(mc);
            if (target.waiting() != null) {
                PacketDistributor.sendToServer(new PedalboardPackets.PlugInstrument(
                        target.waiting().anchor(), target.waiting().restPos()));
                return true;
            }
            if (target.jack() != null) {
                if (target.occupiedBlocked()) {
                    mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.jack_occupied")
                            .withStyle(ChatFormatting.RED), false);
                    return true;
                }
                Vec3 dir = target.jack().worldDir();
                Vec3 rest = target.jack().worldPos().add(dir.x * 0.45, 0, dir.z * 0.45);
                rest = new Vec3(rest.x, Math.floor(target.jack().worldPos().y), rest.z);
                PacketDistributor.sendToServer(new PedalboardPackets.PlugInstrument(target.jack().address(), rest));
                return true;
            }
            return false;
        }

        // 4. Empty-hand direct interaction with Floor Pedals AND Pedalboards (knobs, stomps, unplug, unmount)!
        if (!main.isEmpty() || !player.getOffhandItem().isEmpty()) return false;

        // Shift + Right-click an occupied jack or floor waiting plug -> unplug and return cable!
        if (player.isShiftKeyDown()) {
            WaitingCable waiting = findAimedWaitingPlug(mc);
            if (waiting != null) {
                PacketDistributor.sendToServer(new PedalboardPackets.DisconnectJack(waiting.anchor()));
                return true;
            }
            AimedJack jack = findAimedJack(mc, null, null, false, false);
            if (jack != null && isJackOccupied(mc.level, jack.address())) {
                PacketDistributor.sendToServer(new PedalboardPackets.DisconnectJack(jack.address()));
                return true;
            }
        }

        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return false;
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

            if (player.isShiftKeyDown() && hitUnit.control == null) {
                PacketDistributor.sendToServer(new PedalboardPackets.UnmountPedal(root, unit.unitId()));
                return true;
            }
            if (hitUnit.control != null) {
                PedalSpec.ControlSpec ctrl = hitUnit.control;
                if (mc.options.keyShift.isDown()) ctrl = spec.controls.get(ctrl.outerPartner());
                int initial = unit.state().value(ctrl.index());
                var drag = new KnobDrag(root, unit.unitId(), spec, ctrl, initial, heading(look));
                ControlDrag.hold(drag);
                drag.readout(initial);
                return true;
            }
            if (spec.hasFootSwitch()) {
                PacketDistributor.sendToServer(new PedalboardPackets.ToggleBoardStomp(root, unit.unitId()));
                return true;
            }
        }
        return false;
    }

    private static boolean handleCableClick(Minecraft mc, Player player, ItemStack stack, PedalCableItem cableItem) {
        PedalSpec.JackKind preferredKind = pendingCable != null ? compatiblePartner(pendingCable.start.resolveKind(mc.level)) : null;
        AimedJack target = findAimedJack(mc, cableItem.kind, preferredKind, pendingCable != null, false);
        if (target == null && pendingCable != null) {
            // Also check if player clicked the same start jack to cancel, or an occupied/incompatible jack for clear feedback.
            target = findAimedJack(mc, cableItem.kind, null, false, false);
        }

        if (pendingCable != null && player.isShiftKeyDown() && target == null
                && !(mc.hitResult instanceof BlockHitResult hit && mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof PedalboardBlock)) {
            pendingCable = null;
            mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.routing.cancelled"), false);
            return true;
        }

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
            if (isJackOccupied(mc.level, target.address())) {
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.jack_occupied")
                        .withStyle(ChatFormatting.RED), false);
                return true;
            }
            var kindA = pendingCable.start.resolveKind(mc.level);
            var kindB = target.address().resolveKind(mc.level);
            if (kindA == null || kindB == null || !kindA.compatibleWith(kindB)) {
                mc.gui.setOverlayMessage(Component.translatable("pedalboard.create_media_systems.incompatible_jacks")
                        .withStyle(ChatFormatting.RED), false);
                return true;
            }
            if (pendingCable.start.pos().equals(target.address().pos())
                    && pendingCable.start.unitId() == target.address().unitId()) {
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

        // Clicking a floor/ground block (NOT a board, pedal, speaker, or mixer!) while routing a Shield from AUDIO_IN -> Waiting Shield!
        if (pendingCable.kind == PedalCableItem.Kind.SHIELD
                && pendingCable.start.resolveKind(mc.level) == PedalSpec.JackKind.AUDIO_IN
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            var hitBlock = mc.level.getBlockState(hit.getBlockPos()).getBlock();
            if (!(hitBlock instanceof PedalboardBlock) && !(hitBlock instanceof PedalBlock)
                    && !(hitBlock instanceof SpeakerBlock) && !(hitBlock instanceof LineMixerBlock)) {
                Vec3 restPos = hit.getLocation();
                Vec3 anchorPos = pendingCable.start.worldPosition(mc.level);
                if (anchorPos != null && anchorPos.distanceTo(restPos) <= 3.8) {
                    PacketDistributor.sendToServer(new PedalboardPackets.PlaceWaitingShield(
                            pendingCable.mainHand, pendingCable.start, restPos));
                    pendingCable = null;
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Resolves what an Electric Guitar / Keytar right-click targets:
     * 1) A floor Waiting Shield Plug
     * 2) Any connectable AUDIO_IN jack (free or waiting-anchored) on a nearby board/pedal/mixer/speaker
     * 3) Clicking directly on a pedal body whose AUDIO_IN is free (so clicking "INPUT" text works too!)
     */
    private static GuitarTarget findGuitarTarget(Minecraft mc) {
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return new GuitarTarget(null, null, false);

        WaitingCable waiting = findAimedWaitingPlug(mc);
        if (waiting != null) {
            return new GuitarTarget(waiting, null, false);
        }

        // Direct aim at a connectable (free or waiting-anchored) AUDIO_IN jack!
        AimedJack connectable = findAimedJack(mc, PedalCableItem.Kind.SHIELD, PedalSpec.JackKind.AUDIO_IN, true, true);
        if (connectable != null) {
            return new GuitarTarget(null, connectable, false);
        }

        // Fallback: aiming directly at a mounted board pedal or floor pedal that has a free/waiting AUDIO_IN jack!
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = hit.getBlockPos();
            BlockState state = level.getBlockState(hitPos);
            if (state.getBlock() instanceof PedalboardBlock) {
                BlockPos root = PedalboardBlock.root(hitPos, state);
                if (level.getBlockEntity(root) instanceof PedalboardBlockEntity board) {
                    var hitUnit = raycastMountedPedal(board, ControlDrag.look(root));
                    if (hitUnit != null) {
                        AimedJack pedalIn = firstConnectableAudioIn(level, board, hitUnit.pedal, hitUnit.spec);
                        if (pedalIn != null) return new GuitarTarget(null, pedalIn, false);
                    }
                }
            } else if (state.getBlock() instanceof PedalBlock && level.getBlockEntity(hitPos) instanceof PedalBlockEntity pedal) {
                PedalSpec spec = pedal.spec();
                if (spec != null) {
                    Direction front = state.getValue(PedalBlock.FACING);
                    for (PedalSpec.JackSpec j : spec.jacks) {
                        if (j.kind() != PedalSpec.JackKind.AUDIO_IN) continue;
                        JackAddress addr = JackAddress.floor(hitPos, j.name());
                        if (isConnectableForGuitar(level, addr)) {
                            Vec3 wp = PedalSpec.floorWorldPoint(hitPos, front, j.position());
                            Vec3 wd = PedalSpec.floorWorldDir(front, j.direction());
                            Component lbl = spec.displayName().copy().append(" · ").append(j.label());
                            return new GuitarTarget(null, new AimedJack(addr, wp, wd, j.kind(), lbl, shortTag(j)), false);
                        }
                    }
                }
            }
        }

        // Check if player aimed straight at an already-occupied AUDIO_IN jack -> report occupied instead of opening UI!
        AimedJack occupiedIn = findAimedJack(mc, PedalCableItem.Kind.SHIELD, PedalSpec.JackKind.AUDIO_IN, false, true);
        if (occupiedIn != null && !isConnectableForGuitar(level, occupiedIn.address())) {
            return new GuitarTarget(null, occupiedIn, true);
        }
        return new GuitarTarget(null, null, false);
    }

    @Nullable
    private static AimedJack firstConnectableAudioIn(Level level, PedalboardBlockEntity board,
                                                     MountedPedal unit, PedalSpec spec) {
        for (PedalSpec.JackSpec j : spec.jacks) {
            if (j.kind() != PedalSpec.JackKind.AUDIO_IN) continue;
            JackAddress addr = JackAddress.board(board.getBlockPos(), unit.unitId(), j.name());
            if (!isConnectableForGuitar(level, addr)) continue;
            Vec3 wp = BoardGeometry.mountedJackWorld(board.getBlockPos(), board.facing(), board.size(),
                    board.finish(), board.pedals(), unit, j);
            Vec3 wd = BoardGeometry.mountedJackWorldDir(board.getBlockPos(), board.facing(), board.size(),
                    board.finish(), board.pedals(), unit, j);
            Component lbl = spec.displayName().copy().append(" · ").append(j.label());
            return new AimedJack(addr, wp, wd, j.kind(), lbl, shortTag(j));
        }
        return null;
    }

    private static List<VisibleJack> collectVisibleCableJacks(Level level, Player player, PedalCableItem.Kind cableKind,
                                                              @Nullable PendingCable pending, boolean sneaking,
                                                              @Nullable AimedJack hovered) {
        List<VisibleJack> out = new ArrayList<>();
        PedalSpec.JackKind startKind = pending != null ? pending.start.resolveKind(level) : null;
        Vec3 startPos = pending != null ? pending.start.worldPosition(level) : null;

        double scanRadius = (pending != null && cableKind == PedalCableItem.Kind.SHIELD) ? 16.0 : 7.0;
        for (AimedJack j : scanNearbyJacks(level, player, scanRadius, cableKind)) {
            boolean isStart = pending != null && j.address().equals(pending.start);
            boolean occupied = isJackOccupied(level, j.address());
            boolean isHovered = hovered != null && hovered.address().equals(j.address());

            if (isStart) {
                out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                        COLOR_START, true, "START", isHovered));
                continue;
            }
            if (pending != null) {
                if (occupied || startKind == null || !startKind.compatibleWith(j.kind())) continue;
                if (pending.start.pos().equals(j.address().pos()) && pending.start.unitId() == j.address().unitId()) continue;
                if (startPos != null && startPos.distanceTo(j.worldPos()) > cableKind.maxLength + 0.25) continue;
                out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                        COLOR_COMPATIBLE, true, j.shortTag(), isHovered));
            } else {
                if (occupied) {
                    if (sneaking) {
                        out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                                COLOR_UNPLUG, false, "×", isHovered));
                    }
                    continue;
                }
                int col = switch (j.kind()) {
                    case AUDIO_IN -> COLOR_AUDIO_IN;
                    case AUDIO_OUT -> COLOR_AUDIO_OUT;
                    case DC_OUT -> COLOR_DC_OUT;
                    case DC_IN -> COLOR_DC_IN;
                };
                out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                        col, false, j.shortTag(), isHovered));
            }
        }
        return out;
    }

    private static List<VisibleJack> collectVisibleGuitarJacks(Level level, Player player, @Nullable AimedJack hovered) {
        List<VisibleJack> out = new ArrayList<>();
        for (AimedJack j : scanNearbyJacks(level, player, 7.0, PedalCableItem.Kind.SHIELD)) {
            if (j.kind() != PedalSpec.JackKind.AUDIO_IN) continue;
            if (!isConnectableForGuitar(level, j.address())) continue;
            boolean isHovered = hovered != null && hovered.address().equals(j.address());
            out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                    COLOR_GUITAR_IN, true, "IN", isHovered));
        }
        return out;
    }

    private static List<VisibleJack> collectOccupiedJacks(Level level, Player player, @Nullable AimedJack hovered) {
        List<VisibleJack> out = new ArrayList<>();
        for (AimedJack j : scanNearbyJacks(level, player, 6.0, null)) {
            if (!isJackOccupied(level, j.address())) continue;
            boolean isHovered = hovered != null && hovered.address().equals(j.address());
            out.add(new VisibleJack(j.address(), j.worldPos(), j.worldDir(), j.kind(),
                    COLOR_UNPLUG, false, "×", isHovered));
        }
        return out;
    }

    /** Scans all loaded pedalboards, floor pedals, line mixers, and speakers near {@code player}. */
    private static List<AimedJack> scanNearbyJacks(Level level, Player player, double radius,
                                                   @Nullable PedalCableItem.Kind filterKind) {
        List<AimedJack> found = new ArrayList<>();
        Vec3 center = player.getEyePosition();
        double maxDistSq = radius * radius;
        BlockPos pPos = player.blockPosition();
        int rChunks = (int) Math.ceil(radius / 16.0) + 1;
        int baseCx = pPos.getX() >> 4;
        int baseCz = pPos.getZ() >> 4;
        boolean allowExternalAudio = filterKind == null || filterKind == PedalCableItem.Kind.SHIELD;

        for (int cx = baseCx - rChunks; cx <= baseCx + rChunks; cx++) {
            for (int cz = baseCz - rChunks; cz <= baseCz + rChunks; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos pos = be.getBlockPos();
                    if (Vec3.atCenterOf(pos).distanceToSqr(center) > (radius + 3.0) * (radius + 3.0)) continue;

                    if (be instanceof PedalboardBlockEntity board) {
                        for (MountedPedal unit : board.pedals()) {
                            PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                            if (spec == null) continue;
                            for (PedalSpec.JackSpec jack : spec.jacks) {
                                if (!matchesCableKind(jack.kind(), filterKind)) continue;
                                Vec3 wp = BoardGeometry.mountedJackWorld(pos, board.facing(), board.size(),
                                        board.finish(), board.pedals(), unit, jack);
                                if (wp.distanceToSqr(center) > maxDistSq) continue;
                                Vec3 wd = BoardGeometry.mountedJackWorldDir(pos, board.facing(), board.size(),
                                        board.finish(), board.pedals(), unit, jack);
                                Component lbl = spec.displayName().copy().append(" · ").append(jack.label());
                                found.add(new AimedJack(JackAddress.board(pos, unit.unitId(), jack.name()),
                                        wp, wd, jack.kind(), lbl, shortTag(jack)));
                            }
                        }
                    } else if (be instanceof PedalBlockEntity pedal) {
                        PedalSpec spec = pedal.spec();
                        if (spec == null) continue;
                        Direction front = pedal.getBlockState().getValue(PedalBlock.FACING);
                        for (PedalSpec.JackSpec jack : spec.jacks) {
                            if (!matchesCableKind(jack.kind(), filterKind)) continue;
                            Vec3 wp = PedalSpec.floorWorldPoint(pos, front, jack.position());
                            if (wp.distanceToSqr(center) > maxDistSq) continue;
                            Vec3 wd = PedalSpec.floorWorldDir(front, jack.direction());
                            Component lbl = spec.displayName().copy().append(" · ").append(jack.label());
                            found.add(new AimedJack(JackAddress.floor(pos, jack.name()),
                                    wp, wd, jack.kind(), lbl, shortTag(jack)));
                        }
                    } else if (allowExternalAudio && be instanceof LineMixerBlock.Entity mixer) {
                        for (int ch = 0; ch < mixer.channels(); ch++) {
                            JackAddress addr = JackAddress.mixerChannel(pos, ch);
                            Vec3 wp = addr.worldPosition(level);
                            if (wp == null || wp.distanceToSqr(center) > maxDistSq) continue;
                            Vec3 wd = addr.worldDirection(level);
                            String chNum = "CH" + (mixer.firstChannel() + ch + 1);
                            Component lbl = Component.translatable("block.create_media_systems.line_mixer")
                                    .append(" · " + chNum);
                            found.add(new AimedJack(addr, wp, wd, PedalSpec.JackKind.AUDIO_IN, lbl, chNum));
                        }
                    } else if (allowExternalAudio && be instanceof SpeakerBlock.Entity) {
                        JackAddress addr = JackAddress.speaker(pos);
                        Vec3 wp = addr.worldPosition(level);
                        if (wp == null || wp.distanceToSqr(center) > maxDistSq) continue;
                        Vec3 wd = addr.worldDirection(level);
                        Component lbl = be.getBlockState().getBlock().getName().copy().append(" · IN");
                        found.add(new AimedJack(addr, wp, wd, PedalSpec.JackKind.AUDIO_IN, lbl, "IN"));
                    }
                }
            }
        }
        return found;
    }

    /**
     * Finds the closest jack to the player's look ray across ALL nearby boards, floor pedals, mixers, and speakers —
     * works reliably even for back-edge DC jacks, side jacks near board rims, and under-mounted Power Supplies!
     */
    @Nullable
    private static AimedJack findAimedJack(Minecraft mc, @Nullable PedalCableItem.Kind filterKind,
                                           @Nullable PedalSpec.JackKind exactKind, boolean connectableOnly,
                                           boolean allowWaiting) {
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return null;

        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();
        double reach = player.blockInteractionRange() + 1.0;

        AimedJack best = null;
        double bestScore = Double.POSITIVE_INFINITY;

        for (AimedJack cand : scanNearbyJacks(level, player, reach, filterKind)) {
            if (exactKind != null && cand.kind() != exactKind) continue;
            if (connectableOnly) {
                if (allowWaiting) {
                    if (!isConnectableForGuitar(level, cand.address())) continue;
                } else if (isJackOccupied(level, cand.address())) {
                    continue;
                }
            }
            // Test slightly outward along the jack normal where the plug sits too!
            double beaconShift = cand.address().isBoard() ? 0.024 : 0.045;
            Vec3 testPt = cand.worldPos().add(cand.worldDir().scale(beaconShift));
            double perpSq = Math.min(rayPointDistSq(eye, dir, cand.worldPos(), reach),
                    rayPointDistSq(eye, dir, testPt, reach));
            double maxRadius = cand.address().isBoard() ? (allowWaiting ? 0.16 : 0.14)
                    : (cand.address().isSpeaker() || cand.address().mixerChannelIndex() >= 0) ? 0.34 : 0.24;
            if (perpSq < maxRadius * maxRadius) {
                double dist = eye.distanceTo(cand.worldPos());
                double score = perpSq + dist * 0.0004;
                if (score < bestScore) {
                    bestScore = score;
                    best = cand;
                }
            }
        }
        if (best != null) return best;

        // Direct block hit fallback for Speakers and Line Mixers (lets players click the front of a speaker cleanly!).
        boolean allowExternalAudio = filterKind == null || filterKind == PedalCableItem.Kind.SHIELD;
        if (allowExternalAudio && (exactKind == null || exactKind == PedalSpec.JackKind.AUDIO_IN)
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = hit.getBlockPos();
            BlockState hitState = level.getBlockState(hitPos);
            if (hitState.getBlock() instanceof SpeakerBlock && level.getBlockEntity(hitPos) instanceof SpeakerBlock.Entity) {
                JackAddress addr = JackAddress.speaker(hitPos);
                boolean ok = !connectableOnly || (allowWaiting ? isConnectableForGuitar(level, addr) : !isJackOccupied(level, addr));
                Vec3 wp = addr.worldPosition(level);
                if (ok && wp != null) {
                    Component lbl = hitState.getBlock().getName().copy().append(" · IN");
                    return new AimedJack(addr, wp, addr.worldDirection(level), PedalSpec.JackKind.AUDIO_IN, lbl, "IN");
                }
            } else if (hitState.getBlock() instanceof LineMixerBlock) {
                BlockPos root = LineMixerBlock.root(hitPos, hitState);
                if (level.getBlockEntity(root) instanceof LineMixerBlock.Entity mixer) {
                    AimedJack nearestCh = null;
                    double nearestSq = Double.POSITIVE_INFINITY;
                    for (int ch = 0; ch < mixer.channels(); ch++) {
                        JackAddress addr = JackAddress.mixerChannel(root, ch);
                        boolean ok = !connectableOnly || (allowWaiting ? isConnectableForGuitar(level, addr) : !isJackOccupied(level, addr));
                        Vec3 wp = addr.worldPosition(level);
                        if (!ok || wp == null) continue;
                        double dSq = wp.distanceToSqr(hit.getLocation());
                        if (dSq < nearestSq) {
                            nearestSq = dSq;
                            String chNum = "CH" + (mixer.firstChannel() + ch + 1);
                            Component lbl = Component.translatable("block.create_media_systems.line_mixer").append(" · " + chNum);
                            nearestCh = new AimedJack(addr, wp, addr.worldDirection(level), PedalSpec.JackKind.AUDIO_IN, lbl, chNum);
                        }
                    }
                    if (nearestCh != null) return nearestCh;
                }
            }
        }
        return null;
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
            float extraY = unit.layer() == org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer.ON_RISER
                    ? 2.3f * PedalSpec.BOARD_SCALE
                    : unit.layer() == org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer.UNDER
                    ? -BoardGeometry.SLAT_THICKNESS - spec.height * PedalSpec.BOARD_SCALE * 0.5f : 0f;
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
    private static WaitingCable findAimedWaitingPlug(Minecraft mc) {
        Player player = mc.player;
        if (player == null) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();
        double reach = player.blockInteractionRange() + 1.0;
        WaitingCable best = null;
        double bestDistSq = 0.28 * 0.28;
        for (WaitingCable w : PedalClientState.snapshot().waiting()) {
            if (w.restPos().distanceTo(eye) > reach) continue;
            double perpSq = rayPointDistSq(eye, dir, w.restPos().add(0, 0.03, 0), reach);
            if (perpSq < bestDistSq) {
                bestDistSq = perpSq;
                best = w;
            }
        }
        return best;
    }

    @Nullable
    private static PedalSpec.JackKind compatiblePartner(@Nullable PedalSpec.JackKind kind) {
        if (kind == null) return null;
        return switch (kind) {
            case AUDIO_IN -> PedalSpec.JackKind.AUDIO_OUT;
            case AUDIO_OUT -> PedalSpec.JackKind.AUDIO_IN;
            case DC_IN -> PedalSpec.JackKind.DC_OUT;
            case DC_OUT -> PedalSpec.JackKind.DC_IN;
        };
    }

    private static String shortTag(PedalSpec.JackSpec jack) {
        return switch (jack.name()) {
            case "in" -> "IN";
            case "out" -> "OUT";
            case "dc" -> "9V DC";
            case "in_a" -> "IN A";
            case "out_a" -> "OUT A";
            case "in_b" -> "IN B";
            case "out_b" -> "OUT B";
            default -> jack.name().toUpperCase(java.util.Locale.ROOT).replace('_', ' ');
        };
    }

    private static boolean matchesCableKind(PedalSpec.JackKind jackKind, @Nullable PedalCableItem.Kind cableKind) {
        if (cableKind == null) return true;
        return cableKind == PedalCableItem.Kind.DC ? jackKind.isDc() : jackKind.isAudio();
    }

    private static boolean isConnectableForGuitar(Level level, JackAddress addr) {
        if (hasWaitingCableAt(addr)) return true;
        return !isJackOccupied(level, addr);
    }

    private static boolean hasWaitingCableAt(JackAddress addr) {
        for (WaitingCable w : PedalClientState.snapshot().waiting()) {
            if (w.anchor().equals(addr)) return true;
        }
        return false;
    }

    private static boolean isJackOccupied(Level level, JackAddress addr) {
        if (PedalClientState.snapshot().isJackOccupiedExternally(addr)) return true;
        if (addr.isBoard() && level.getBlockEntity(addr.pos()) instanceof PedalboardBlockEntity board) {
            return board.isJackOccupiedInternally(addr.unitId(), addr.jackName());
        }
        return false;
    }

    private static double rayPointDistSq(Vec3 eye, Vec3 unitDir, Vec3 point, double maxDist) {
        Vec3 v = point.subtract(eye);
        double t = v.dot(unitDir);
        if (t < 0 || t > maxDist) return Double.POSITIVE_INFINITY;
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
