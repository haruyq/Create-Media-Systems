package org.haruyq.mediasystems.blocks.piano.grand;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.List;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.MediaSystems;
import org.jetbrains.annotations.Nullable;

public final class PianoPackets {
    public static final int BATCH_LIMIT = 96;
    private static final PacketCodec<ByteBuf, List<PianoEvent>> EVENTS = PianoEvent.CODEC.apply(PacketCodecs.list(BATCH_LIMIT));
    private static final PacketCodec<ByteBuf, Vec3> POSITION = PacketCodec.composite(
            PacketCodecs.DOUBLE, Vec3::x, PacketCodecs.DOUBLE, Vec3::y, PacketCodecs.DOUBLE, Vec3::z, Vec3::new);
    private static Client client;

    private PianoPackets() {}

    public interface Client {
        void open(Open packet);
        void update(Update packet);
        void end(End packet);
    }

    public enum Action {
        CLOSE, ROOF, KEYBOARD_LID, PLAY;

        private static Action command(int id) {
            return switch (id) {
                case 0 -> CLOSE;
                case 1 -> ROOF;
                case 2 -> KEYBOARD_LID;
                default -> throw new DecoderException("Invalid grand piano command");
            };
        }
    }

    public static void client(Client handler) { client = handler; }

    public record Target(int carrier, BlockPos pos) {
        public Target {
            pos = pos.immutable();
        }

        public static final PacketCodec<ByteBuf, Target> CODEC = PacketCodec.composite(
                PacketCodecs.VAR_INT, Target::carrier, PacketCodecs.BLOCK_POS, Target::pos, Target::new);

        public static Target placed(BlockPos pos) { return new Target(-1, pos); }
        public boolean mounted() { return carrier >= 0; }
    }

    public record Frame(Vec3 origin, boolean lidOpen) {
        static final PacketCodec<ByteBuf, Frame> CODEC = PacketCodec.composite(
                POSITION, Frame::origin, PacketCodecs.BOOL, Frame::lidOpen, Frame::new);
    }

    public record Open(Target target, int session, Frame frame) implements MsPacket {
        static final PacketType<Open> TYPE = PacketType.of(MediaSystems.id("piano_open"), Open.class);
        static final PacketCodec<ByteBuf, Open> CODEC = PacketCodec.composite(Target.CODEC, Open::target,
                PacketCodecs.VAR_INT, Open::session, Frame.CODEC, Open::frame, Open::new);
        @Override public PacketType<Open> packetType() { return TYPE; }
    }

    public record Play(Target target, int session, List<PianoEvent> events) implements MsPacket {
        static final PacketType<Play> TYPE = PacketType.of(MediaSystems.id("piano_play"), Play.class);
        static final PacketCodec<ByteBuf, Play> CODEC = PacketCodec.composite(Target.CODEC, Play::target,
                PacketCodecs.VAR_INT, Play::session, EVENTS, Play::events, Play::new);
        @Override public PacketType<Play> packetType() { return TYPE; }
    }

    public record Update(Target target, int session, Frame frame, boolean snapshot, List<PianoEvent> events)
            implements MsPacket {
        static final PacketType<Update> TYPE = PacketType.of(MediaSystems.id("piano_update"), Update.class);
        static final PacketCodec<ByteBuf, Update> CODEC = PacketCodec.composite(Target.CODEC, Update::target,
                PacketCodecs.VAR_INT, Update::session, Frame.CODEC, Update::frame, PacketCodecs.BOOL, Update::snapshot,
                EVENTS, Update::events, Update::new);
        @Override public PacketType<Update> packetType() { return TYPE; }
    }

    public record Command(Target target, int session, Action action) implements MsPacket {
        static final PacketType<Command> TYPE = PacketType.of(MediaSystems.id("piano_command"), Command.class);
        static final PacketCodec<ByteBuf, Command> CODEC = PacketCodec.composite(Target.CODEC, Command::target,
                PacketCodecs.VAR_INT, Command::session, PacketCodecs.idMapper(Action::command, Action::ordinal),
                Command::action, Command::new);
        @Override public PacketType<Command> packetType() { return TYPE; }
    }

    public record End(Target target, int session) implements MsPacket {
        static final PacketType<End> TYPE = PacketType.of(MediaSystems.id("piano_end"), End.class);
        static final PacketCodec<ByteBuf, End> CODEC = PacketCodec.composite(Target.CODEC, End::target,
                PacketCodecs.VAR_INT, End::session, End::new);
        @Override public PacketType<End> packetType() { return TYPE; }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(Open.TYPE, Open.CODEC, (packet, context) -> { if (client != null) client.open(packet); });
        registrar.playToClient(Update.TYPE, Update.CODEC, (packet, context) -> { if (client != null) client.update(packet); });
        registrar.playToClient(End.TYPE, End.CODEC, (packet, context) -> { if (client != null) client.end(packet); });
        registrar.playToServer(Play.TYPE, Play.CODEC, (packet, context) -> {
            ServerPlayer player = context.player();
            if (player != null) {
                var piano = find(player, packet.target);
                if (piano != null) piano.play(player, packet.session, packet.events);
            }
        });
        registrar.playToServer(Command.TYPE, Command.CODEC, (packet, context) -> {
            ServerPlayer player = context.player();
            if (player != null) {
                var piano = find(player, packet.target);
                if (piano != null) piano.command(player, packet.session, packet.action);
            }
        });
    }

    @Nullable
    private static PianoSession find(ServerPlayer player, Target target) {
        var level = player.serverLevel();
        if (target.mounted()) return null;
        if (level.isLoaded(target.pos()) && level.getBlockEntity(target.pos()) instanceof PianoBlockEntity piano) {
            return piano.session();
        }
        return null;
    }
}
