package org.haruyq.mediasystems.lighting;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.stream.StreamPackets;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

public final class AnalysisPackets {
    public static final int BATCH_SIZE = 64;
    public static final UUID NONE = new UUID(0, 0);

    private AnalysisPackets() {
    }

    private static void uuid(ByteBuf buf, UUID id) {
        buf.writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(ByteBuf buf) {
        return new UUID(buf.readLong(), buf.readLong());
    }

    private static void frames(ByteBuf buf, List<AnalysisFrame> frames) {
        if (frames.size() > BATCH_SIZE) {
            throw new IllegalArgumentException("Too many analysis frames");
        }
        buf.writeByte(frames.size());
        frames.forEach(frame -> AnalysisFrame.CODEC.encode(buf, frame));
    }

    private static List<AnalysisFrame> frames(ByteBuf buf) {
        int count = buf.readUnsignedByte();
        if (count > BATCH_SIZE) {
            throw new DecoderException("Too many analysis frames");
        }
        List<AnalysisFrame> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            frames.add(AnalysisFrame.CODEC.decode(buf));
        }
        return List.copyOf(frames);
    }

    public record State(UUID source, UUID session, int generation, UUID owner, BlockPos pos, String track,
                        String next, int height, long millis, boolean active, AnalysisDelay delay)
            implements MsPacket {
        public static final PacketType<State> TYPE = PacketType.of(MediaSystems.id("analysis_state"), State.class);
        public static final PacketCodec<ByteBuf, State> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            buf.writeInt(value.generation);
            uuid(buf, value.owner);
            PacketCodecs.BLOCK_POS.encode(buf, value.pos);
            StreamPackets.URL.encode(buf, value.track);
            StreamPackets.URL.encode(buf, value.next);
            buf.writeInt(value.height).writeLong(value.millis).writeBoolean(value.active);
            AnalysisDelay.CODEC.encode(buf, value.delay);
        }, buf -> new State(uuid(buf), uuid(buf), buf.readInt(), uuid(buf), PacketCodecs.BLOCK_POS.decode(buf),
                StreamPackets.URL.decode(buf), StreamPackets.URL.decode(buf), buf.readInt(), buf.readLong(), buf.readBoolean(),
                AnalysisDelay.CODEC.decode(buf)));

        @Override
        public PacketType<State> packetType() {
            return TYPE;
        }
    }

    public record Status(UUID source, UUID session, boolean ready, long millis, int lagMillis, long clientSentNanos,
                         int upstreamMillis) implements MsPacket {
        public static final PacketType<Status> TYPE = PacketType.of(MediaSystems.id("analysis_status"), Status.class);
        public static final PacketCodec<ByteBuf, Status> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            buf.writeBoolean(value.ready).writeLong(value.millis).writeInt(value.lagMillis)
                    .writeLong(value.clientSentNanos).writeInt(value.upstreamMillis);
        }, buf -> new Status(uuid(buf), uuid(buf), buf.readBoolean(), buf.readLong(), buf.readInt(), buf.readLong(), buf.readInt()));

        @Override
        public PacketType<Status> packetType() {
            return TYPE;
        }
    }

    public record Clock(UUID source, UUID session, long echoClientSent, long serverMediaMillis) implements MsPacket {
        public static final PacketType<Clock> TYPE = PacketType.of(MediaSystems.id("analysis_clock"), Clock.class);
        public static final PacketCodec<ByteBuf, Clock> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            buf.writeLong(value.echoClientSent).writeLong(value.serverMediaMillis);
        }, buf -> new Clock(uuid(buf), uuid(buf), buf.readLong(), buf.readLong()));

        @Override
        public PacketType<Clock> packetType() {
            return TYPE;
        }
    }

    public record Upload(UUID source, UUID session, int generation, long sequence, String track,
                         boolean prepared, List<AnalysisFrame> frames) implements MsPacket {
        public static final PacketType<Upload> TYPE = PacketType.of(MediaSystems.id("analysis_upload"), Upload.class);
        public static final PacketCodec<ByteBuf, Upload> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            buf.writeInt(value.generation).writeLong(value.sequence);
            StreamPackets.URL.encode(buf, value.track);
            buf.writeBoolean(value.prepared);
            AnalysisPackets.frames(buf, value.frames);
        }, buf -> new Upload(uuid(buf), uuid(buf), buf.readInt(), buf.readLong(), StreamPackets.URL.decode(buf),
                buf.readBoolean(), AnalysisPackets.frames(buf)));

        @Override
        public PacketType<Upload> packetType() {
            return TYPE;
        }
    }

    public record Batch(UUID source, UUID session, String track, boolean prepared,
                        List<AnalysisFrame> frames) implements MsPacket {
        public static final PacketType<Batch> TYPE = PacketType.of(MediaSystems.id("analysis_batch"), Batch.class);
        public static final PacketCodec<ByteBuf, Batch> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            StreamPackets.URL.encode(buf, value.track);
            buf.writeBoolean(value.prepared);
            AnalysisPackets.frames(buf, value.frames);
        }, buf -> new Batch(uuid(buf), uuid(buf), StreamPackets.URL.decode(buf), buf.readBoolean(), AnalysisPackets.frames(buf)));

        @Override
        public PacketType<Batch> packetType() {
            return TYPE;
        }
    }

    public record Accepted(UUID source, UUID session, int generation, long sequence) implements MsPacket {
        public static final PacketType<Accepted> TYPE = PacketType.of(MediaSystems.id("analysis_accepted"), Accepted.class);
        public static final PacketCodec<ByteBuf, Accepted> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            buf.writeInt(value.generation).writeLong(value.sequence);
        }, buf -> new Accepted(uuid(buf), uuid(buf), buf.readInt(), buf.readLong()));

        @Override
        public PacketType<Accepted> packetType() {
            return TYPE;
        }
    }

    public record Received(UUID source, UUID session, String track, long millis) implements MsPacket {
        public static final PacketType<Received> TYPE = PacketType.of(MediaSystems.id("analysis_received"), Received.class);
        public static final PacketCodec<ByteBuf, Received> CODEC = PacketCodec.of((buf, value) -> {
            uuid(buf, value.source);
            uuid(buf, value.session);
            StreamPackets.URL.encode(buf, value.track);
            buf.writeLong(value.millis);
        }, buf -> new Received(uuid(buf), uuid(buf), StreamPackets.URL.decode(buf), buf.readLong()));

        @Override
        public PacketType<Received> packetType() {
            return TYPE;
        }
    }

    public static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(State.TYPE, State.CODEC, (state, context) -> AnalysisPlayback.state(state));
        registrar.playToClient(Clock.TYPE, Clock.CODEC, (clock, context) -> AnalysisPlayback.clock(clock));
        registrar.playToClient(Batch.TYPE, Batch.CODEC, (batch, context) -> AnalysisPlayback.batch(batch));
        registrar.playToClient(Accepted.TYPE, Accepted.CODEC, (accepted, context) -> AnalysisPlayback.accepted(accepted));
        registrar.playToServer(Status.TYPE, Status.CODEC,
                (status, context) -> AnalysisCoordinator.status((ServerPlayer) context.player(), status));
        registrar.playToServer(Upload.TYPE, Upload.CODEC,
                (upload, context) -> AnalysisCoordinator.upload((ServerPlayer) context.player(), upload));
        registrar.playToServer(Received.TYPE, Received.CODEC,
                (received, context) -> AnalysisCoordinator.received((ServerPlayer) context.player(), received));
    }
}
