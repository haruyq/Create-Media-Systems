package org.haruyq.mediasystems.items.instrument;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.List;
import java.util.UUID;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.items.instrument.WearableInstruments.Kind;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;

public final class WearablePackets {
    public static final int CLOSE = -1;
    private static final PacketCodec<ByteBuf, List<Integer>> EVENTS = PacketCodecs.VAR_INT.apply(PacketCodecs.list(104));

    public interface Client {
        void open(Open packet);
        void update(Update packet);
        void guitar(GuitarOutput packet);
    }

    private static Client client;

    private WearablePackets() {}

    public static void client(Client receiver) { client = receiver; }

    public record Open(int session, boolean mainHand, Kind kind) implements MsPacket {
        static final PacketType<Open> TYPE = PacketType.of(MediaSystems.id("wearable_open"), Open.class);
        static final PacketCodec<ByteBuf, Open> CODEC = PacketCodec.composite(PacketCodecs.VAR_INT, Open::session,
                PacketCodecs.BOOL, Open::mainHand, PacketCodecs.VAR_INT.map(Kind::byId, kind -> kind.wireId), Open::kind, Open::new);
        @Override public PacketType<Open> packetType() { return TYPE; }
    }

    public record Input(int session, int message) implements MsPacket {
        static final PacketType<Input> TYPE = PacketType.of(MediaSystems.id("wearable_input"), Input.class);
        static final PacketCodec<ByteBuf, Input> CODEC = PacketCodec.composite(PacketCodecs.VAR_INT, Input::session,
                PacketCodecs.VAR_INT, Input::message, Input::new);
        @Override public PacketType<Input> packetType() { return TYPE; }
    }

    public record Update(UUID player, int session, int flags, KeytarFinish finish, boolean snapshot, List<Integer> events)
            implements MsPacket {
        static final PacketType<Update> TYPE = PacketType.of(MediaSystems.id("wearable_update"), Update.class);
        static final PacketCodec<ByteBuf, Update> CODEC = PacketCodec.composite(PacketCodecs.UUID, Update::player,
                PacketCodecs.VAR_INT, Update::session, PacketCodecs.BYTE.map(Byte::intValue, Integer::byteValue), Update::flags,
                KeytarFinish.STREAM_CODEC, Update::finish, PacketCodecs.BOOL, Update::snapshot, EVENTS, Update::events, Update::new);
        public Kind kind() { return Kind.fromFlags(flags); }
        @Override public PacketType<Update> packetType() { return TYPE; }
    }

    public record GuitarInput(int session, byte[] frame) implements MsPacket {
        static final PacketType<GuitarInput> TYPE = PacketType.of(MediaSystems.id("guitar_input"), GuitarInput.class);
        static final PacketCodec<ByteBuf, GuitarInput> CODEC = PacketCodec.composite(
                PacketCodecs.VAR_INT, GuitarInput::session, GuitarFrame.CODEC, GuitarInput::frame, GuitarInput::new);
        @Override public PacketType<GuitarInput> packetType() { return TYPE; }
    }

    public record GuitarOutput(UUID player, int session, byte[] frame) implements MsPacket {
        static final PacketType<GuitarOutput> TYPE = PacketType.of(MediaSystems.id("guitar_output"), GuitarOutput.class);
        static final PacketCodec<ByteBuf, GuitarOutput> CODEC = PacketCodec.composite(PacketCodecs.UUID, GuitarOutput::player,
                PacketCodecs.VAR_INT, GuitarOutput::session, GuitarFrame.CODEC, GuitarOutput::frame, GuitarOutput::new);
        @Override public PacketType<GuitarOutput> packetType() { return TYPE; }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToServer(GuitarInput.TYPE, GuitarInput.CODEC, (packet, context) -> {
            ServerPlayer player = context.player();
            if (player != null) WearableInstruments.guitar(player, packet.session, packet.frame);
        });
        registrar.playToClient(GuitarOutput.TYPE, GuitarOutput.CODEC, (packet, context) -> { if (client != null) client.guitar(packet); });
        registrar.playToClient(Open.TYPE, Open.CODEC, (packet, context) -> { if (client != null) client.open(packet); });
        registrar.playToClient(Update.TYPE, Update.CODEC, (packet, context) -> { if (client != null) client.update(packet); });
        registrar.playToServer(Input.TYPE, Input.CODEC, (packet, context) -> {
            ServerPlayer player = context.player();
            if (player != null) WearableInstruments.input(player, packet.session, packet.message);
        });
    }
}
