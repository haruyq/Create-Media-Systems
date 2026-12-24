package org.haruyq.mediasystems.blocks.piano.pxs1100we;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.List;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

public final class KeyboardPackets {
    public static final int BATCH = 96;
    static final int MAX_SPEAKERS = 8;
    private static final PacketCodec<ByteBuf, List<KeyboardMidi>> INPUT = KeyboardMidi.CODEC.apply(PacketCodecs.list(BATCH));
    // A full snapshot can carry a velocity prefix, press and release for each note on each channel.
    private static final PacketCodec<ByteBuf, List<KeyboardMidi>> STATE = KeyboardMidi.CODEC.apply(PacketCodecs.list(6300));
    private static final PacketCodec<ByteBuf, Vec3> VEC = PacketCodec.composite(
            PacketCodecs.DOUBLE, Vec3::x, PacketCodecs.DOUBLE, Vec3::y, PacketCodecs.DOUBLE, Vec3::z, Vec3::new);
    private static Client client;

    private KeyboardPackets() {}

    public enum Action {
        CLOSE, POWER, VOLUME, WHEEL, FONT, MAIN, LAYER, LOWER, LAYER_ON, SPLIT_ON, SPLIT_KEY,
        TRANSPOSE, TOUCH, REVERB, CHORUS, METRONOME, BPM, BEATS, POLYPHONY, RECORD, PLAY,
        RACK, STAND, SOUND_MODE, PANIC, PEDAL
    }

    public interface Client {
        void open(Open packet);
        void update(Update packet);
        void end(End packet);
    }

    public static void client(Client receiver) { client = receiver; }

    public record Target(int carrier, BlockPos pos) {
        public Target {
            pos = pos.immutable();
        }

        static final PacketCodec<ByteBuf, Target> CODEC = PacketCodec.composite(
                PacketCodecs.VAR_INT, Target::carrier, PacketCodecs.BLOCK_POS, Target::pos, Target::new);

        public static Target placed(BlockPos pos) { return new Target(-1, pos); }
        public boolean mounted() { return carrier >= 0; }
    }

    public record Frame(Vec3 left, Vec3 right) {
        static final PacketCodec<ByteBuf, Frame> CODEC = PacketCodec.composite(VEC, Frame::left, VEC, Frame::right, Frame::new);
        public Vec3 centre() { return left.lerp(right, .5); }
    }

    public record Output(BlockPos pos, Streams.Sound sound, float volume) {
        static final PacketCodec<ByteBuf, Output> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, Output::pos, Streams.Sound.CODEC, Output::sound,
                PacketCodecs.FLOAT, Output::volume, Output::new);
    }

    public record Routing(boolean external, List<Output> outputs) {
        public static final Routing INTERNAL = new Routing(false, List.of());
        static final PacketCodec<ByteBuf, Routing> CODEC = PacketCodec.composite(
                PacketCodecs.BOOL, Routing::external, Output.CODEC.apply(PacketCodecs.list(MAX_SPEAKERS)),
                Routing::outputs, Routing::new);
    }

    public record Open(Target target, int token, boolean browser, int color) implements MsPacket {
        static final PacketType<Open> TYPE = PacketType.of(MediaSystems.id("keyboard_open"), Open.class);
        static final PacketCodec<ByteBuf, Open> CODEC = PacketCodec.composite(Target.CODEC, Open::target,
                PacketCodecs.VAR_INT, Open::token, PacketCodecs.BOOL, Open::browser, PacketCodecs.VAR_INT, Open::color, Open::new);
        @Override public PacketType<Open> packetType() { return TYPE; }
    }

    public record Update(Target target, Frame frame, CompoundTag view, boolean snapshot, List<KeyboardMidi> events,
            Routing routing, int token, int color)
            implements MsPacket {
        static final PacketType<Update> TYPE = PacketType.of(MediaSystems.id("keyboard_update"), Update.class);
        static final PacketCodec<ByteBuf, Update> CODEC = PacketCodec.of((buf, packet) -> {
            Target.CODEC.encode(buf, packet.target);
            Frame.CODEC.encode(buf, packet.frame);
            PacketCodecs.COMPOUND_TAG.encode(buf, packet.view);
            buf.writeBoolean(packet.snapshot);
            STATE.encode(buf, packet.events);
            Routing.CODEC.encode(buf, packet.routing);
            PacketCodecs.VAR_INT.encode(buf, packet.token);
            PacketCodecs.VAR_INT.encode(buf, packet.color);
        }, buf -> new Update(Target.CODEC.decode(buf), Frame.CODEC.decode(buf), PacketCodecs.COMPOUND_TAG.decode(buf),
                buf.readBoolean(), STATE.decode(buf), Routing.CODEC.decode(buf), PacketCodecs.VAR_INT.decode(buf),
                PacketCodecs.VAR_INT.decode(buf)));
        @Override public PacketType<Update> packetType() { return TYPE; }
    }

    public record End(Target target, int token) implements MsPacket {
        static final PacketType<End> TYPE = PacketType.of(MediaSystems.id("keyboard_end"), End.class);
        static final PacketCodec<ByteBuf, End> CODEC = PacketCodec.composite(Target.CODEC, End::target,
                PacketCodecs.VAR_INT, End::token, End::new);
        @Override public PacketType<End> packetType() { return TYPE; }
    }

    public record Play(Target target, int token, List<KeyboardMidi> events) implements MsPacket {
        static final PacketType<Play> TYPE = PacketType.of(MediaSystems.id("keyboard_play"), Play.class);
        static final PacketCodec<ByteBuf, Play> CODEC = PacketCodec.composite(Target.CODEC, Play::target,
                PacketCodecs.VAR_INT, Play::token, INPUT, Play::events, Play::new);
        @Override public PacketType<Play> packetType() { return TYPE; }
    }

    public record Command(Target target, int token, int action, int first, int second, String text) implements MsPacket {
        static final PacketType<Command> TYPE = PacketType.of(MediaSystems.id("keyboard_command"), Command.class);
        static final PacketCodec<ByteBuf, Command> CODEC = PacketCodec.composite(Target.CODEC, Command::target,
                PacketCodecs.VAR_INT, Command::token, PacketCodecs.VAR_INT, Command::action,
                PacketCodecs.VAR_INT, Command::first, PacketCodecs.VAR_INT, Command::second,
                PacketCodecs.stringUtf8(96), Command::text, Command::new);
        @Override public PacketType<Command> packetType() { return TYPE; }
    }

    static void register(MsNetwork.Registrar registrar) {
        registrar.playToClient(Open.TYPE, Open.CODEC, (p, ctx) -> { if (client != null) client.open(p); });
        registrar.playToClient(Update.TYPE, Update.CODEC, (p, ctx) -> { if (client != null) client.update(p); });
        registrar.playToClient(End.TYPE, End.CODEC, (p, ctx) -> { if (client != null) client.end(p); });
        registrar.playToServer(Play.TYPE, Play.CODEC, (p, ctx) -> {
            ServerPlayer player = ctx.player();
            if (player != null) {
                var runtime = find(player, p.target);
                if (runtime != null) runtime.play(player, p.token, p.events);
            }
        });
        registrar.playToServer(Command.TYPE, Command.CODEC, (p, ctx) -> {
            ServerPlayer player = ctx.player();
            if (player != null && p.action >= 0 && p.action < Action.values().length) {
                var action = Action.values()[p.action];
                if (action == Action.WHEEL && !KeyboardBlock.looksAtKnob(player, p.target)) return;
                var runtime = find(player, p.target);
                if (runtime != null) runtime.command(player, p.token, action, p.first, p.second, p.text);
            }
        });
    }

    @Nullable private static KeyboardRuntime find(ServerPlayer player, Target target) {
        var level = player.serverLevel();
        if (target.mounted()) return null;
        if (level.isLoaded(target.pos()) && level.getBlockEntity(target.pos()) instanceof KeyboardBlockEntity keyboard) return keyboard.runtime();
        return null;
    }
}
