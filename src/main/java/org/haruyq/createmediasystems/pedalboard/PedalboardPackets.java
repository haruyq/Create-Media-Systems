package org.haruyq.createmediasystems.pedalboard;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Reach;
import org.haruyq.createmediasystems.advancement.CmsAdvancements;
import org.haruyq.createmediasystems.advancement.CmsEvent;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;

/** All client <-> server network payloads for pedalboards, pedals, cables, and instrument shield hookups. */
public final class PedalboardPackets {
    public interface ClientReceiver {
        void onNetworkSync(PedalNetworkSnapshot snapshot);
    }

    private static ClientReceiver clientReceiver;

    private PedalboardPackets() {
    }

    public static void client(ClientReceiver receiver) {
        clientReceiver = receiver;
    }

    private static final StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

    /** S -> C: Full network snapshot for the player's current dimension. */
    public record NetworkSync(PedalNetworkSnapshot snapshot) implements CustomPacketPayload {
        public static final Type<NetworkSync> TYPE = new Type<>(CreateMediaSystems.id("pedal_network_sync"));
        public static final StreamCodec<ByteBuf, NetworkSync> CODEC =
                PedalNetworkSnapshot.STREAM_CODEC.map(NetworkSync::new, NetworkSync::snapshot);

        @Override
        public Type<NetworkSync> type() {
            return TYPE;
        }
    }

    /** C -> S: Mount held PedalItem onto a pedalboard at exact (u, v, yawDeg, under). */
    public record MountPedal(BlockPos boardRoot, boolean mainHand, float u, float v, float yawDeg, boolean under)
            implements CustomPacketPayload {
        public static final Type<MountPedal> TYPE = new Type<>(CreateMediaSystems.id("board_mount_pedal"));
        public static final StreamCodec<ByteBuf, MountPedal> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, MountPedal::boardRoot,
                ByteBufCodecs.BOOL, MountPedal::mainHand,
                ByteBufCodecs.FLOAT, MountPedal::u,
                ByteBufCodecs.FLOAT, MountPedal::v,
                ByteBufCodecs.FLOAT, MountPedal::yawDeg,
                ByteBufCodecs.BOOL, MountPedal::under,
                MountPedal::new);

        @Override
        public Type<MountPedal> type() {
            return TYPE;
        }
    }

    /** C -> S: Unmount a pedal from a pedalboard (returning pedal + attached cables). */
    public record UnmountPedal(BlockPos boardRoot, int unitId) implements CustomPacketPayload {
        public static final Type<UnmountPedal> TYPE = new Type<>(CreateMediaSystems.id("board_unmount_pedal"));
        public static final StreamCodec<ByteBuf, UnmountPedal> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, UnmountPedal::boardRoot,
                ByteBufCodecs.VAR_INT, UnmountPedal::unitId,
                UnmountPedal::new);

        @Override
        public Type<UnmountPedal> type() {
            return TYPE;
        }
    }

    /** C -> S: Set a knob/control value on either a floor pedal (unitId = -1) or mounted board pedal (unitId >= 0). */
    public record SetPedalControl(BlockPos pos, int unitId, int controlIndex, int value) implements CustomPacketPayload {
        public static final Type<SetPedalControl> TYPE = new Type<>(CreateMediaSystems.id("pedal_set_control"));
        public static final StreamCodec<ByteBuf, SetPedalControl> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetPedalControl::pos,
                ByteBufCodecs.VAR_INT, SetPedalControl::unitId,
                ByteBufCodecs.VAR_INT, SetPedalControl::controlIndex,
                ByteBufCodecs.VAR_INT, SetPedalControl::value,
                SetPedalControl::new);

        @Override
        public Type<SetPedalControl> type() {
            return TYPE;
        }
    }

    /** C -> S: Stomp/toggle bypass on a mounted board pedal. */
    public record ToggleBoardStomp(BlockPos boardRoot, int unitId) implements CustomPacketPayload {
        public static final Type<ToggleBoardStomp> TYPE = new Type<>(CreateMediaSystems.id("board_toggle_stomp"));
        public static final StreamCodec<ByteBuf, ToggleBoardStomp> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ToggleBoardStomp::boardRoot,
                ByteBufCodecs.VAR_INT, ToggleBoardStomp::unitId,
                ToggleBoardStomp::new);

        @Override
        public Type<ToggleBoardStomp> type() {
            return TYPE;
        }
    }

    /** C -> S: Connect two jacks inside a pedalboard with a Patch or DC cable (with optional waypoints/under-board). */
    public record ConnectBoardCable(BlockPos boardRoot, boolean mainHand,
                                    int fromUnit, String fromJack, int toUnit, String toJack,
                                    List<Waypoint> waypoints) implements CustomPacketPayload {
        public static final Type<ConnectBoardCable> TYPE = new Type<>(CreateMediaSystems.id("board_connect_cable"));
        public static final StreamCodec<ByteBuf, ConnectBoardCable> CODEC = StreamCodec.of(
                (buf, p) -> {
                    BlockPos.STREAM_CODEC.encode(buf, p.boardRoot);
                    buf.writeBoolean(p.mainHand);
                    ByteBufCodecs.VAR_INT.encode(buf, p.fromUnit);
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.fromJack);
                    ByteBufCodecs.VAR_INT.encode(buf, p.toUnit);
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.toJack);
                    Waypoint.STREAM_CODEC.apply(ByteBufCodecs.list(16)).encode(buf, p.waypoints);
                },
                buf -> new ConnectBoardCable(
                        BlockPos.STREAM_CODEC.decode(buf),
                        buf.readBoolean(),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        Waypoint.STREAM_CODEC.apply(ByteBufCodecs.list(16)).decode(buf)));

        @Override
        public Type<ConnectBoardCable> type() {
            return TYPE;
        }
    }

    /** C -> S: Connect two jacks across world blocks with a Shield, Patch, or DC cable. */
    public record ConnectWorldCable(boolean mainHand, JackAddress from, JackAddress to) implements CustomPacketPayload {
        public static final Type<ConnectWorldCable> TYPE = new Type<>(CreateMediaSystems.id("world_connect_cable"));
        public static final StreamCodec<ByteBuf, ConnectWorldCable> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, ConnectWorldCable::mainHand,
                JackAddress.STREAM_CODEC, ConnectWorldCable::from,
                JackAddress.STREAM_CODEC, ConnectWorldCable::to,
                ConnectWorldCable::new);

        @Override
        public Type<ConnectWorldCable> type() {
            return TYPE;
        }
    }

    /** C -> S: Plug a Shield Cable into an AUDIO_IN jack and rest its loose plug on the floor nearby. */
    public record PlaceWaitingShield(boolean mainHand, JackAddress anchor, Vec3 restPos) implements CustomPacketPayload {
        public static final Type<PlaceWaitingShield> TYPE = new Type<>(CreateMediaSystems.id("place_waiting_shield"));
        public static final StreamCodec<ByteBuf, PlaceWaitingShield> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, PlaceWaitingShield::mainHand,
                JackAddress.STREAM_CODEC, PlaceWaitingShield::anchor,
                VEC3, PlaceWaitingShield::restPos,
                PlaceWaitingShield::new);

        @Override
        public Type<PlaceWaitingShield> type() {
            return TYPE;
        }
    }

    /** C -> S: Unplug any internal, external, waiting, or instrument cable at a jack and return the cable item. */
    public record DisconnectJack(JackAddress jack) implements CustomPacketPayload {
        public static final Type<DisconnectJack> TYPE = new Type<>(CreateMediaSystems.id("pedal_disconnect_jack"));
        public static final StreamCodec<ByteBuf, DisconnectJack> CODEC =
                JackAddress.STREAM_CODEC.map(DisconnectJack::new, DisconnectJack::jack);

        @Override
        public Type<DisconnectJack> type() {
            return TYPE;
        }
    }

    /** C -> S: Plug the player's held instrument into an AUDIO_IN jack (or waiting shield plug). */
    public record PlugInstrument(JackAddress anchor, Vec3 fallbackRestPos) implements CustomPacketPayload {
        public static final Type<PlugInstrument> TYPE = new Type<>(CreateMediaSystems.id("instrument_plug_shield"));
        public static final StreamCodec<ByteBuf, PlugInstrument> CODEC = StreamCodec.composite(
                JackAddress.STREAM_CODEC, PlugInstrument::anchor,
                VEC3, PlugInstrument::fallbackRestPos,
                PlugInstrument::new);

        @Override
        public Type<PlugInstrument> type() {
            return TYPE;
        }
    }

    /** C -> S: Manually unplug the player's instrument, leaving the shield plug waiting on the floor. */
    public record UnplugInstrument() implements CustomPacketPayload {
        public static final Type<UnplugInstrument> TYPE = new Type<>(CreateMediaSystems.id("instrument_unplug_shield"));
        public static final StreamCodec<ByteBuf, UnplugInstrument> CODEC = StreamCodec.unit(new UnplugInstrument());

        @Override
        public Type<UnplugInstrument> type() {
            return TYPE;
        }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(NetworkSync.TYPE, NetworkSync.CODEC, (packet, ctx) -> {
            if (clientReceiver != null) clientReceiver.onNetworkSync(packet.snapshot());
        });

        registrar.playToServer(MountPedal.TYPE, MountPedal.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            var board = Reach.blockEntity(player, p.boardRoot(), Reach.HAND + 2, PedalboardBlockEntity.class);
            if (board == null || !player.level().mayInteract(player, p.boardRoot())) return;
            InteractionHand hand = p.mainHand() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof PedalItem pedalItem)) return;
            PedalState state = PedalItem.stateOf(stack, pedalItem.pedalId());
            if (board.mountPedal(state, p.u(), p.v(), p.yawDeg(), p.under()) >= 0) {
                if (!player.isCreative()) stack.shrink(1);
                player.level().playSound(null, p.boardRoot(), SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 0.55f, 1.35f);
                if (p.under()) {
                    CmsAdvancements.award(player, CmsEvent.NEAT_WIRING);
                }
            }
        });

        registrar.playToServer(UnmountPedal.TYPE, UnmountPedal.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            var board = Reach.blockEntity(player, p.boardRoot(), Reach.HAND + 2, PedalboardBlockEntity.class);
            if (board == null || !player.level().mayInteract(player, p.boardRoot())) return;
            List<ItemStack> items = board.unmountPedal(p.unitId());
            if (!items.isEmpty()) {
                if (!player.isCreative()) items.forEach(player.getInventory()::placeItemBackInInventory);
                player.level().playSound(null, p.boardRoot(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.1f);
            }
        });

        registrar.playToServer(SetPedalControl.TYPE, SetPedalControl.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!player.level().mayInteract(player, p.pos())) return;
            if (p.unitId() < 0) {
                var pedal = Reach.blockEntity(player, p.pos(), Reach.HAND + 1, PedalBlockEntity.class);
                if (pedal != null) pedal.setControl(p.controlIndex(), p.value());
            } else {
                var board = Reach.blockEntity(player, p.pos(), Reach.HAND + 2, PedalboardBlockEntity.class);
                if (board != null) board.setControl(p.unitId(), p.controlIndex(), p.value());
            }
        });

        registrar.playToServer(ToggleBoardStomp.TYPE, ToggleBoardStomp.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!player.level().mayInteract(player, p.boardRoot())) return;
            if (p.unitId() < 0) {
                var pedal = Reach.blockEntity(player, p.boardRoot(), Reach.HAND + 1, PedalBlockEntity.class);
                if (pedal != null) {
                    PedalSpec spec = pedal.spec();
                    if (spec != null && spec.hasFootSwitch()) {
                        boolean next = !pedal.pedalState().enabled();
                        pedal.setEnabled(next);
                        player.level().blockEvent(p.boardRoot(), pedal.getBlockState().getBlock(), PedalBlockEntity.PRESS_EVENT, 0);
                        player.level().playSound(null, p.boardRoot(),
                                next ? SoundEvents.STONE_BUTTON_CLICK_ON : SoundEvents.STONE_BUTTON_CLICK_OFF,
                                SoundSource.BLOCKS, .30f, 1.15f);
                    }
                }
            } else {
                var board = Reach.blockEntity(player, p.boardRoot(), Reach.HAND + 2, PedalboardBlockEntity.class);
                if (board != null) {
                    board.toggleStomp(p.unitId(), player);
                }
            }
        });

        registrar.playToServer(ConnectBoardCable.TYPE, ConnectBoardCable.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            var board = Reach.blockEntity(player, p.boardRoot(), Reach.HAND + 2, PedalboardBlockEntity.class);
            if (board == null || !player.level().mayInteract(player, p.boardRoot())) return;
            InteractionHand hand = p.mainHand() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof PedalCableItem cableItem)) return;
            CableKind kind = cableItem.kind == PedalCableItem.Kind.DC ? CableKind.DC : CableKind.PATCH;
            if (cableItem.kind == PedalCableItem.Kind.SHIELD) return;
            if (board.connectInternal(kind, PedalCableItem.colorOf(stack), p.fromUnit(), p.fromJack(),
                    p.toUnit(), p.toJack(), p.waypoints())) {
                if (!player.isCreative()) stack.shrink(1);
                player.level().playSound(null, p.boardRoot(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.45f, 1.4f);
                if (board.finish().slatted && p.waypoints().stream().anyMatch(Waypoint::underBoard)) {
                    CmsAdvancements.award(player, CmsEvent.NEAT_WIRING);
                }
            }
        });

        registrar.playToServer(ConnectWorldCable.TYPE, ConnectWorldCable.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!(player.level() instanceof ServerLevel serverLevel)) return;
            if (!player.level().mayInteract(player, p.from().pos()) || !player.level().mayInteract(player, p.to().pos())) return;
            InteractionHand hand = p.mainHand() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof PedalCableItem cableItem)) return;
            var net = PedalNetworkData.get(serverLevel);
            if (net.connectWorld(serverLevel, cableItem.kind, PedalCableItem.colorOf(stack), p.from(), p.to(), player)) {
                if (!player.isCreative()) stack.shrink(1);
                serverLevel.playSound(null, p.to().pos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5f, 1.35f);
            }
        });

        registrar.playToServer(PlaceWaitingShield.TYPE, PlaceWaitingShield.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!(player.level() instanceof ServerLevel serverLevel)) return;
            if (!player.level().mayInteract(player, p.anchor().pos())) return;
            InteractionHand hand = p.mainHand() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof PedalCableItem cableItem) || cableItem.kind != PedalCableItem.Kind.SHIELD) return;
            if (PedalNetworkData.get(serverLevel).placeWaitingShield(serverLevel, PedalCableItem.colorOf(stack), p.anchor(), p.restPos())) {
                if (!player.isCreative()) stack.shrink(1);
                serverLevel.playSound(null, p.anchor().pos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.45f, 1.25f);
            }
        });

        registrar.playToServer(DisconnectJack.TYPE, DisconnectJack.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!(player.level() instanceof ServerLevel serverLevel)) return;
            if (!player.level().mayInteract(player, p.jack().pos())) return;
            ItemStack returned = ItemStack.EMPTY;
            if (p.jack().isBoard() && serverLevel.getBlockEntity(p.jack().pos()) instanceof PedalboardBlockEntity board) {
                returned = board.disconnectInternalJack(p.jack().unitId(), p.jack().jackName());
            }
            if (returned.isEmpty()) {
                returned = PedalNetworkData.get(serverLevel).disconnectJack(serverLevel, p.jack());
            }
            if (!returned.isEmpty()) {
                if (!player.isCreative()) player.getInventory().placeItemBackInInventory(returned);
                serverLevel.playSound(null, p.jack().pos(), SoundEvents.TRIPWIRE_DETACH, SoundSource.BLOCKS, 0.45f, 1.0f);
            }
        });

        registrar.playToServer(PlugInstrument.TYPE, PlugInstrument.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!(player.level() instanceof ServerLevel serverLevel)) return;
            PedalNetworkData.get(serverLevel).plugInstrument(serverLevel, player, p.anchor(), p.fallbackRestPos());
        });

        registrar.playToServer(UnplugInstrument.TYPE, UnplugInstrument.CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            if (!(player.level() instanceof ServerLevel serverLevel)) return;
            PedalNetworkData.get(serverLevel).unplugToWaiting(serverLevel, player.getUUID(), null);
        });
    }
}
