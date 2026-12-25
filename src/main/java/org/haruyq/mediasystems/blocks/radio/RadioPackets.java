package org.haruyq.mediasystems.blocks.radio;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.stream.StreamPackets;
import org.haruyq.mediasystems.stream.StreamPackets.Target;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** What a transmitter tells the receivers tuned to it (see RadioTransmitterBlock.Transmitter#relay), and its settings. */
public final class RadioPackets {
    /** What a client does with a station's words: RadioAudio, which sets it as the client starts. */
    private static Client client;

    private RadioPackets() {
    }

    public interface Client {
        void play(Play packet);

        void tune(Tune packet);

        void signal(Signal packet);

        void sync(Sync packet);

        void stop(Stop packet);
    }

    public static void client(Client handler) {
        client = handler;
    }

    /**
     * Server → client: load the track {@code url} that {@code station} sends, from {@code seconds} in, as {@code load}
     * of its source (see Streams.Load); it plays once Sync says so.
     */
    public record Play(Target.Radio station, String url, float seconds, long load) implements MsPacket {
        static final PacketType<Play> TYPE = PacketType.of(MediaSystems.id("play_radio"), Play.class);
        static final PacketCodec<ByteBuf, Play> CODEC = PacketCodec.composite(
                Target.Radio.CODEC, Play::station, StreamPackets.URL, Play::url,
                PacketCodecs.FLOAT, Play::seconds, PacketCodecs.VAR_LONG, Play::load, Play::new);

        @Override
        public PacketType<Play> packetType() {
            return TYPE;
        }
    }

    /**
     * Server → client, every relay: {@code station} is still received, its track {@code seconds} in, at {@code volume}
     * (0..1: the station's own, before what its signal here takes off it).
     */
    public record Tune(Target.Radio station, float seconds, float volume) implements MsPacket {
        static final PacketType<Tune> TYPE = PacketType.of(MediaSystems.id("tune_radio"), Tune.class);
        static final PacketCodec<ByteBuf, Tune> CODEC = PacketCodec.composite(
                Target.Radio.CODEC, Tune::station, PacketCodecs.FLOAT, Tune::seconds,
                PacketCodecs.FLOAT, Tune::volume, Tune::new);

        @Override
        public PacketType<Tune> packetType() {
            return TYPE;
        }
    }

    /**
     * Server → client, every relay while their receiver is on: how strong (0..1) the station of its frequency is
     * received where they are; 0 for none.
     */
    public record Signal(float strength) implements MsPacket {
        static final PacketType<Signal> TYPE = PacketType.of(MediaSystems.id("radio_signal"), Signal.class);
        static final PacketCodec<ByteBuf, Signal> CODEC = PacketCodec.composite(PacketCodecs.FLOAT, Signal::strength, Signal::new);

        @Override
        public PacketType<Signal> packetType() {
            return TYPE;
        }
    }

    public record Sync(Target.Radio station, float seconds) implements MsPacket {
        static final PacketType<Sync> TYPE = PacketType.of(MediaSystems.id("sync_radio"), Sync.class);
        static final PacketCodec<ByteBuf, Sync> CODEC = PacketCodec.composite(
                Target.Radio.CODEC, Sync::station, PacketCodecs.FLOAT, Sync::seconds, Sync::new);

        @Override
        public PacketType<Sync> packetType() {
            return TYPE;
        }
    }

    public record Stop(Target.Radio station) implements MsPacket {
        static final PacketType<Stop> TYPE = PacketType.of(MediaSystems.id("stop_radio"), Stop.class);
        static final PacketCodec<ByteBuf, Stop> CODEC = Target.Radio.CODEC.map(Stop::new, Stop::station);

        @Override
        public PacketType<Stop> packetType() {
            return TYPE;
        }
    }

    /** Client → server: the transmitter at {@code transmitter} sends on {@code frequency} (tenths of a MHz). */
    public record SetFrequency(BlockPos transmitter, int frequency) implements MsPacket {
        static final PacketType<SetFrequency> TYPE = PacketType.of(MediaSystems.id("set_radio_frequency"), SetFrequency.class);
        static final PacketCodec<ByteBuf, SetFrequency> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetFrequency::transmitter, PacketCodecs.VAR_INT, SetFrequency::frequency,
                SetFrequency::new);

        @Override
        public PacketType<SetFrequency> packetType() {
            return TYPE;
        }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(Play.TYPE, Play.CODEC, (packet, context) -> client.play(packet));
        registrar.playToClient(Tune.TYPE, Tune.CODEC, (packet, context) -> client.tune(packet));
        registrar.playToClient(Signal.TYPE, Signal.CODEC, (packet, context) -> client.signal(packet));
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (packet, context) -> client.sync(packet));
        registrar.playToClient(Stop.TYPE, Stop.CODEC, (packet, context) -> client.stop(packet));
        registrar.playToServer(SetFrequency.TYPE, SetFrequency.CODEC,
                (packet, context) -> RadioTransmitterBlock.setFrequency((ServerPlayer) context.player(), packet));
    }
}
