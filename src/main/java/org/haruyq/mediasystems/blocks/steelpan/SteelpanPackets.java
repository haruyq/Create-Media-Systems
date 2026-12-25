package org.haruyq.mediasystems.blocks.steelpan;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.Map;
import java.util.WeakHashMap;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.NoteRate;
import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.jetbrains.annotations.Nullable;

public final class SteelpanPackets {
    public static final double HEARING_RANGE = 32;
    private static final Map<ServerPlayer, PlayerInput> INPUTS = new WeakHashMap<>();
    private static final NoteRate LOCAL = new NoteRate();
    private static Client client;

    private SteelpanPackets() {}

    public interface Client {
        void open(Target target);
        void strike(Strike strike);
        /** The player's own strike, played at once; the server's echo of it is skipped. */
        void played(Target target, int midi, int velocity);
    }

    public static void client(Client handler) {
        client = handler;
    }

    public record Target(int carrier, BlockPos pos) {
        static final PacketCodec<ByteBuf, Target> CODEC = PacketCodec.composite(
                PacketCodecs.VAR_INT, Target::carrier, PacketCodecs.BLOCK_POS, Target::pos, Target::new);

        public Target {
            pos = pos.immutable();
        }

        public static Target placed(BlockPos pos) {
            return new Target(-1, pos);
        }

        public boolean mounted() {
            return carrier >= 0;
        }

        @Nullable
        public Vec3 origin(Level level, float partial) {
            if (mounted()) return null;
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof SteelpanBlock.Entity pan)
                    || pan.isRemoved()) return null;
            return project(level, pos, soundPosition(pos));
        }

        static Vec3 soundPosition(BlockPos pos) {
            return Vec3.atBottomCenterOf(pos).add(0, SteelpanLayout.DATA.rim_height() - .1, 0);
        }

        static Vec3 project(Level level, BlockPos anchor, Vec3 local) {
            return level.isClientSide ? SableCompat.toRenderWorld(level, anchor, local)
                    : SableCompat.toWorld(level, anchor, local);
        }
    }

    private record Open(Target target) implements MsPacket {
        private static final PacketType<Open> TYPE = PacketType.of(MediaSystems.id("steelpan_open"), Open.class);
        private static final PacketCodec<ByteBuf, Open> CODEC = Target.CODEC.map(Open::new, Open::target);

        @Override public PacketType<Open> packetType() { return TYPE; }
    }

    public record Play(Target target, int midi, int velocity) implements MsPacket {
        private static final PacketType<Play> TYPE = PacketType.of(MediaSystems.id("steelpan_play"), Play.class);
        private static final PacketCodec<ByteBuf, Play> CODEC = PacketCodec.composite(
                Target.CODEC, Play::target, PacketCodecs.VAR_INT, Play::midi, PacketCodecs.VAR_INT, Play::velocity, Play::new);

        @Override public PacketType<Play> packetType() { return TYPE; }
    }

    public record Strike(Target target, int midi, int velocity, boolean left) implements MsPacket {
        private static final PacketType<Strike> TYPE = PacketType.of(MediaSystems.id("steelpan_strike"), Strike.class);
        static final PacketCodec<ByteBuf, Strike> CODEC = PacketCodec.composite(
                Target.CODEC, Strike::target, PacketCodecs.VAR_INT, Strike::midi,
                PacketCodecs.VAR_INT, Strike::velocity, PacketCodecs.BOOL, Strike::left, Strike::new);

        @Override public PacketType<Strike> packetType() { return TYPE; }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(Open.TYPE, Open.CODEC, (packet, context) -> {
            if (client != null) client.open(packet.target());
        });
        registrar.playToClient(Strike.TYPE, Strike.CODEC, (packet, context) -> {
            if (client != null && valid(packet.midi(), packet.velocity())) client.strike(packet);
        });
        registrar.playToServer(Play.TYPE, Play.CODEC, (packet, context) -> {
            ServerPlayer player = context.player();
            if (player != null) play(player, packet);
        });
    }

    static void open(ServerPlayer player, Target target) {
        if (!canPlay(player, target)) return;
        var input = INPUTS.computeIfAbsent(player, ignored -> new PlayerInput());
        input.target = target;
        input.level = player.serverLevel();
        MsNetwork.sendToPlayer(player, new Open(target));
    }

    private static void play(ServerPlayer player, Play packet) {
        if (!valid(packet.midi(), packet.velocity())) return;
        var target = packet.target();
        var input = INPUTS.get(player);
        if (input == null || input.level != player.serverLevel() || !target.equals(input.target)
                || !canPlay(player, target) || !input.take(player.tickCount)) return;
        if (!target.mounted() && player.level().getBlockEntity(target.pos()) instanceof SteelpanBlock.Entity pan) {
            pan.strike(packet.midi(), packet.velocity());
            CmsAdvancements.awardInstrument(player, CmsEvent.PLAY_STEELPAN);
        }
    }

    /** Client side: plays the screen's strike at once when the server would accept it too. */
    public static void playLocally(Player player, Target target, int midi, int velocity) {
        if (valid(midi, velocity) && canPlay(player, target) && LOCAL.take(player.tickCount)) played(target, midi, velocity);
    }

    static void played(Target target, int midi, int velocity) {
        if (client != null) client.played(target, midi, velocity);
    }

    public static boolean canPlay(Player player, Target target) {
        Vec3 origin = target.origin(player.level(), 1);
        return player.isAlive() && !player.isSpectator() && origin != null
                && SableCompat.eye(player, 1).distanceToSqr(origin) <= Reach.HAND * Reach.HAND
                && player.level().mayInteract(player, BlockPos.containing(origin));
    }

    static boolean valid(int midi, int velocity) {
        return SteelpanLayout.contains(midi) && velocity >= 1 && velocity <= 127;
    }

    static void broadcast(ServerLevel level, Strike strike) {
        Vec3 origin = strike.target().origin(level, 1);
        if (origin == null) return;
        for (var player : level.players()) {
            if (SableCompat.eye(player, 1).distanceToSqr(origin) <= HEARING_RANGE * HEARING_RANGE) {
                MsNetwork.sendToPlayer(player, strike);
            }
        }
    }

    private static final class PlayerInput extends NoteRate {
        Target target;
        ServerLevel level;
    }
}
