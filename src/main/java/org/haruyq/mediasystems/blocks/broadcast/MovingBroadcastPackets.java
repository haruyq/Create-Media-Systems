package org.haruyq.mediasystems.blocks.broadcast;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.stream.StreamPackets;
import org.haruyq.mediasystems.stream.Streams;

/** A pose supplied by the server lets listeners hear a tower even when its carrier is outside tracking range. */
public final class MovingBroadcastPackets {
    private static final PacketCodec<ByteBuf, Vec3> VECTOR = PacketCodec.composite(
            PacketCodecs.DOUBLE, Vec3::x, PacketCodecs.DOUBLE, Vec3::y, PacketCodecs.DOUBLE, Vec3::z, Vec3::new);
    private static Client client;

    private MovingBroadcastPackets() {}

    public interface Client {
        void play(Play packet);
        void update(Update packet);
        void sync(Sync packet);
        void stop(Stop packet);
    }

    public static void client(Client handler) {
        client = handler;
    }

    public record Frame(int contraption, BlockPos head, Vec3 origin, Vec3 east, Vec3 up) {
        static final PacketCodec<ByteBuf, Frame> CODEC = PacketCodec.composite(
                PacketCodecs.VAR_INT, Frame::contraption, PacketCodecs.BLOCK_POS, Frame::head,
                VECTOR, Frame::origin, VECTOR, Frame::east, VECTOR, Frame::up, Frame::new);

        public static Vec3 mouth(BlockPos head) {
            return head.getCenter().add(0, .26, 0);
        }

        public static Frame at(int contraption, BlockPos head, UnaryOperator<Vec3> world) {
            Vec3 mouth = mouth(head);
            Vec3 origin = world.apply(mouth);
            return new Frame(contraption, head, origin, world.apply(mouth.add(1, 0, 0)).subtract(origin).normalize(),
                    world.apply(mouth.add(0, 1, 0)).subtract(origin).normalize());
        }

        public Vec3 towards(Vec3 listener) {
            Vec3 displacement = listener.subtract(origin);
            return new Vec3(displacement.dot(east), displacement.dot(up), displacement.dot(east.cross(up)));
        }
    }

    public record Signal(String url, float seconds, Optional<BlockPos> source, long load) {
        static final PacketCodec<ByteBuf, Signal> CODEC = PacketCodec.composite(
                StreamPackets.URL, Signal::url, PacketCodecs.FLOAT, Signal::seconds,
                PacketCodecs.optional(PacketCodecs.BLOCK_POS), Signal::source, PacketCodecs.VAR_LONG, Signal::load, Signal::new);
    }

    public record Play(UUID id, Signal signal, Streams.Channel channel, BroadcastProfile profile, Frame frame)
            implements MsPacket {
        static final PacketType<Play> TYPE = PacketType.of(MediaSystems.id("play_moving_broadcast"), Play.class);
        static final PacketCodec<ByteBuf, Play> CODEC = PacketCodec.composite(
                PacketCodecs.UUID, Play::id, Signal.CODEC, Play::signal,
                Streams.Channel.CODEC, Play::channel, BroadcastProfile.CODEC, Play::profile, Frame.CODEC, Play::frame, Play::new);

        @Override
        public PacketType<Play> packetType() {
            return TYPE;
        }
    }

    public record Update(UUID id, float seconds, float volume, Frame frame) implements MsPacket {
        static final PacketType<Update> TYPE = PacketType.of(MediaSystems.id("update_moving_broadcast"), Update.class);
        static final PacketCodec<ByteBuf, Update> CODEC = PacketCodec.composite(
                PacketCodecs.UUID, Update::id, PacketCodecs.FLOAT, Update::seconds,
                PacketCodecs.FLOAT, Update::volume, Frame.CODEC, Update::frame, Update::new);

        @Override
        public PacketType<Update> packetType() {
            return TYPE;
        }
    }

    public record Sync(UUID id, float seconds) implements MsPacket {
        static final PacketType<Sync> TYPE = PacketType.of(MediaSystems.id("sync_moving_broadcast"), Sync.class);
        static final PacketCodec<ByteBuf, Sync> CODEC = PacketCodec.composite(
                PacketCodecs.UUID, Sync::id, PacketCodecs.FLOAT, Sync::seconds, Sync::new);

        @Override
        public PacketType<Sync> packetType() {
            return TYPE;
        }
    }

    public record Stop(UUID id) implements MsPacket {
        static final PacketType<Stop> TYPE = PacketType.of(MediaSystems.id("stop_moving_broadcast"), Stop.class);
        static final PacketCodec<ByteBuf, Stop> CODEC = PacketCodecs.UUID.map(Stop::new, Stop::id);

        @Override
        public PacketType<Stop> packetType() {
            return TYPE;
        }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(Play.TYPE, Play.CODEC, (packet, context) -> client.play(packet));
        registrar.playToClient(Update.TYPE, Update.CODEC, (packet, context) -> client.update(packet));
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (packet, context) -> client.sync(packet));
        registrar.playToClient(Stop.TYPE, Stop.CODEC, (packet, context) -> client.stop(packet));
    }
}
