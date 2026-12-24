package org.haruyq.mediasystems.stream;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import org.haruyq.mediasystems.blocks.broadcast.MovingBroadcastPackets;
import org.haruyq.mediasystems.blocks.radio.RadioPackets;

import java.util.Optional;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.audio.AcousticProbe;

import org.jetbrains.annotations.Nullable;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class StreamPackets {
    public static final PacketCodec<ByteBuf, String> URL = PacketCodecs.stringUtf8(UrlPolicy.MAX_LENGTH);

    /** What a client does with the server's words: ClientStreams, which sets it as the client starts. */
    private static Client client;

    private StreamPackets() {
    }

    public interface Client {
        void play(PlayAtBlock payload);

        void retune(RetuneAtBlock payload);

        void sync(SyncAtBlock payload);

        void stop(StopAtBlock payload);

        default void occlusion(OcclusionAtBlock payload) {
        }
    }

    public static void client(Client handler) {
        client = handler;
    }

    /**
     * The emitter a client tells the server about: a block's, by its place, a moving broadcaster's, or a radio
     * transmitter's.
     */
    public sealed interface Target {
        PacketCodec<ByteBuf, Target> CODEC = PacketCodecs.VAR_INT.dispatch(target -> {
            if (target instanceof Block) return 0;
            if (target instanceof Mobile) return 1;
            if (target instanceof Radio) return 2;
            throw new IllegalArgumentException("Unknown stream target " + target);
        }, id -> switch (id) {
            case 0 -> Block.CODEC;
            case 1 -> Mobile.CODEC;
            case 2 -> Radio.CODEC;
            default -> throw new IllegalArgumentException("Unknown stream target " + id);
        });

        /** What tells its listener to play what it has loaded, from {@code seconds} in. */
        MsPacket sync(float seconds);

        /** What tells its listener it stopped. */
        MsPacket stop();

        /** The emitter at {@code pos} as it plays the source at {@code source}: one linked to a mixer plays several. */
        record Block(BlockPos pos, BlockPos source) implements Target {
            static final PacketCodec<ByteBuf, Block> CODEC = PacketCodec.composite(
                    PacketCodecs.BLOCK_POS, Block::pos,
                    PacketCodecs.BLOCK_POS, Block::source,
                    Block::new);

            @Override
            public MsPacket sync(float seconds) {
                return new SyncAtBlock(pos, source, seconds);
            }

            @Override
            public MsPacket stop() {
                return new StopAtBlock(pos, source);
            }
        }

        record Mobile(UUID id) implements Target {
            static final PacketCodec<ByteBuf, Mobile> CODEC = PacketCodecs.UUID.map(Mobile::new, Mobile::id);

            @Override
            public MsPacket sync(float seconds) {
                return new MovingBroadcastPackets.Sync(id, seconds);
            }

            @Override
            public MsPacket stop() {
                return new MovingBroadcastPackets.Stop(id);
            }
        }

        /** The radio transmitter at {@code pos} as it sends the source at {@code source} to the receivers tuned to it. */
        record Radio(BlockPos pos, BlockPos source) implements Target {
            public static final PacketCodec<ByteBuf, Radio> CODEC = PacketCodec.composite(
                    PacketCodecs.BLOCK_POS, Radio::pos,
                    PacketCodecs.BLOCK_POS, Radio::source,
                    Radio::new);

            @Override
            public MsPacket sync(float seconds) {
                return new RadioPackets.Sync(this, seconds);
            }

            @Override
            public MsPacket stop() {
                return new RadioPackets.Stop(this);
            }
        }
    }

    /**
     * Server → client: stream {@code url} from the emitter at {@code pos}, sounding as {@code sound} and heard over
     * {@code range}, from {@code startSeconds} in. {@code video} is the source whose video it is (and its disc's
     * quality), which its player also plays for that source's displays to show. {@code load} says which load of its source's
     * track it is (see Streams.Load): streams of one load are one playback, however far apart they come (while it
     * loads, every one of them says 0 s, so their time can't tell); 0 if unknown.
     */
    public record PlayAtBlock(String url, BlockPos pos, float startSeconds, EmitterRange range,
                              Streams.Sound sound, Optional<Streams.Video> video, long load) implements MsPacket {
        public static final PacketType<PlayAtBlock> TYPE = PacketType.of(MediaSystems.id("play_at_block"), PlayAtBlock.class);
        public static final PacketCodec<ByteBuf, PlayAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.STRING_UTF8, PlayAtBlock::url,
                PacketCodecs.BLOCK_POS, PlayAtBlock::pos,
                PacketCodecs.FLOAT, PlayAtBlock::startSeconds,
                EmitterRange.STREAM_CODEC, PlayAtBlock::range,
                Streams.Sound.CODEC, PlayAtBlock::sound,
                PacketCodecs.optional(Streams.Video.CODEC), PlayAtBlock::video,
                PacketCodecs.VAR_LONG, PlayAtBlock::load,
                PlayAtBlock::new);

        @Override
        public PacketType<PlayAtBlock> packetType() {
            return TYPE;
        }
    }

    /**
     * Server → client: the stream of the source at {@code source} from the block at {@code pos} keeps playing with
     * new range and volume.
     */
    public record RetuneAtBlock(BlockPos pos, BlockPos source, EmitterRange range) implements MsPacket {
        public static final PacketType<RetuneAtBlock> TYPE = PacketType.of(MediaSystems.id("retune_at_block"), RetuneAtBlock.class);
        public static final PacketCodec<ByteBuf, RetuneAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, RetuneAtBlock::pos,
                PacketCodecs.BLOCK_POS, RetuneAtBlock::source,
                EmitterRange.STREAM_CODEC, RetuneAtBlock::range,
                RetuneAtBlock::new);

        @Override
        public PacketType<RetuneAtBlock> packetType() {
            return TYPE;
        }
    }

    /**
     * Client → server: the stream of the emitter {@code target} is loaded here, its track {@code duration} seconds long
     * (0 if unknown; see Streams#started); a block's waits paused until SyncAtBlock says to play it.
     */
    public record Started(Target target, float duration) implements MsPacket {
        public static final PacketType<Started> TYPE = PacketType.of(MediaSystems.id("started_at_block"), Started.class);
        public static final PacketCodec<ByteBuf, Started> CODEC = PacketCodec.composite(
                Target.CODEC, Started::target,
                PacketCodecs.FLOAT, Started::duration,
                Started::new);

        @Override
        public PacketType<Started> packetType() {
            return TYPE;
        }
    }

    /**
     * Server → client: play the stream of the source at {@code source} from the block at {@code pos} that Started
     * said was loaded, from {@code seconds} in: the top, once every listener of a fresh track has it, or where it is,
     * for one that loaded it later or joined it playing (see Streams#started).
     */
    public record SyncAtBlock(BlockPos pos, BlockPos source, float seconds) implements MsPacket {
        public static final PacketType<SyncAtBlock> TYPE = PacketType.of(MediaSystems.id("sync_at_block"), SyncAtBlock.class);
        public static final PacketCodec<ByteBuf, SyncAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SyncAtBlock::pos,
                PacketCodecs.BLOCK_POS, SyncAtBlock::source,
                PacketCodecs.FLOAT, SyncAtBlock::seconds,
                SyncAtBlock::new);

        @Override
        public PacketType<SyncAtBlock> packetType() {
            return TYPE;
        }
    }

    /** Server → client: the block at {@code pos} stopped streaming the source at {@code source}. */
    public record StopAtBlock(BlockPos pos, BlockPos source) implements MsPacket {
        public static final PacketType<StopAtBlock> TYPE = PacketType.of(MediaSystems.id("stop_at_block"), StopAtBlock.class);
        public static final PacketCodec<ByteBuf, StopAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, StopAtBlock::pos,
                PacketCodecs.BLOCK_POS, StopAtBlock::source,
                StopAtBlock::new);

        @Override
        public PacketType<StopAtBlock> packetType() {
            return TYPE;
        }
    }

    /** Compact wire form of {@link AcousticProbe.PathResult} for speakers outside client render distance. */
    public record PathOcclusion(
            float directLow, float directMid, float directHigh,
            float portalLow, float portalMid, float portalHigh,
            float portalDirX, float portalDirY, float portalDirZ,
            float portalExtraDelaySec, float occlusionFactor
    ) {
        public static final PathOcclusion BLOCKED = from(AcousticProbe.PathResult.BLOCKED);
        public static final PacketCodec<ByteBuf, PathOcclusion> CODEC = PacketCodec.of(
                (buf, p) -> {
                    buf.writeFloat(p.directLow);
                    buf.writeFloat(p.directMid);
                    buf.writeFloat(p.directHigh);
                    buf.writeFloat(p.portalLow);
                    buf.writeFloat(p.portalMid);
                    buf.writeFloat(p.portalHigh);
                    buf.writeFloat(p.portalDirX);
                    buf.writeFloat(p.portalDirY);
                    buf.writeFloat(p.portalDirZ);
                    buf.writeFloat(p.portalExtraDelaySec);
                    buf.writeFloat(p.occlusionFactor);
                },
                buf -> new PathOcclusion(
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat()
                )
        );

        public static PathOcclusion from(AcousticProbe.PathResult r) {
            return new PathOcclusion(
                    r.directLow(), r.directMid(), r.directHigh(),
                    r.portalLow(), r.portalMid(), r.portalHigh(),
                    r.portalDirX(), r.portalDirY(), r.portalDirZ(),
                    r.portalExtraDelaySec(), r.occlusionFactor()
            );
        }

        public AcousticProbe.PathResult toPathResult() {
            return new AcousticProbe.PathResult(
                    directLow, directMid, directHigh,
                    portalLow, portalMid, portalHigh,
                    portalDirX, portalDirY, portalDirZ,
                    portalExtraDelaySec, occlusionFactor
            );
        }

        public boolean approxEquals(@Nullable PathOcclusion other) {
            if (other == null) return false;
            return Math.abs(directLow - other.directLow) < 0.02f
                    && Math.abs(directMid - other.directMid) < 0.02f
                    && Math.abs(directHigh - other.directHigh) < 0.02f
                    && Math.abs(portalLow - other.portalLow) < 0.02f
                    && Math.abs(portalMid - other.portalMid) < 0.02f
                    && Math.abs(occlusionFactor - other.occlusionFactor) < 0.03f;
        }
    }

    /**
     * Server → client: authoritative 3-band occlusion & portal attenuation computed in ServerLevel
     * when a speaker or its path extends near/past the player's client render distance, so placed walls
     * in client-unloaded chunks never become acoustically transparent.
     */
    public record OcclusionAtBlock(BlockPos pos, BlockPos source, PathOcclusion occlusion) implements MsPacket {
        public static final PacketType<OcclusionAtBlock> TYPE = PacketType.of(MediaSystems.id("occlusion_at_block"), OcclusionAtBlock.class);
        public static final PacketCodec<ByteBuf, OcclusionAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, OcclusionAtBlock::pos,
                PacketCodecs.BLOCK_POS, OcclusionAtBlock::source,
                PathOcclusion.CODEC, OcclusionAtBlock::occlusion,
                OcclusionAtBlock::new);

        @Override
        public PacketType<OcclusionAtBlock> packetType() {
            return TYPE;
        }
    }

    /**
     * Client → server: {@code downloaded} (0..1) of the video {@code url} the source at {@code pos} plays is kept on
     * that client (see VideoSource#downloaded).
     */
    public record DownloadedAtBlock(BlockPos pos, String url, float downloaded) implements MsPacket {
        public static final PacketType<DownloadedAtBlock> TYPE = PacketType.of(MediaSystems.id("downloaded_at_block"), DownloadedAtBlock.class);
        public static final PacketCodec<ByteBuf, DownloadedAtBlock> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, DownloadedAtBlock::pos,
                PacketCodecs.STRING_UTF8, DownloadedAtBlock::url,
                PacketCodecs.FLOAT, DownloadedAtBlock::downloaded,
                DownloadedAtBlock::new);

        @Override
        public PacketType<DownloadedAtBlock> packetType() {
            return TYPE;
        }
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToClient(PlayAtBlock.TYPE, PlayAtBlock.CODEC, (payload, context) -> client.play(payload));
        registrar.playToClient(RetuneAtBlock.TYPE, RetuneAtBlock.CODEC, (payload, context) -> client.retune(payload));
        registrar.playToClient(SyncAtBlock.TYPE, SyncAtBlock.CODEC, (payload, context) -> client.sync(payload));
        registrar.playToClient(StopAtBlock.TYPE, StopAtBlock.CODEC, (payload, context) -> client.stop(payload));
        registrar.playToClient(OcclusionAtBlock.TYPE, OcclusionAtBlock.CODEC, (payload, context) -> client.occlusion(payload));
        registrar.playToServer(Started.TYPE, Started.CODEC,
                (payload, context) -> Streams.started((ServerPlayer) context.player(), payload.target(), payload.duration()));
        registrar.playToServer(DownloadedAtBlock.TYPE, DownloadedAtBlock.CODEC,
                (payload, context) -> downloaded((ServerPlayer) context.player(), payload));
    }

    private static void downloaded(ServerPlayer player, DownloadedAtBlock payload) {
        ServerLevel level = player.serverLevel();
        if (level.isLoaded(payload.pos()) && level.getBlockEntity(payload.pos()) instanceof VideoSource source
                && Streams.listeners(level, payload.pos()).contains(player)) {
            source.downloaded(player, payload.url(), payload.downloaded());
        }
    }
}
