package org.haruyq.createmediasystems.stream;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import org.haruyq.createmediasystems.blocks.broadcast.MovingBroadcastPackets;
import org.haruyq.createmediasystems.blocks.radio.RadioPackets;

import java.util.Optional;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.audio.AcousticProbe;

import org.jetbrains.annotations.Nullable;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.codec.NeoForgeStreamCodecs;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StreamPackets {
    public static final StreamCodec<ByteBuf, String> URL = ByteBufCodecs.stringUtf8(UrlPolicy.MAX_LENGTH);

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
     * The emitter a client tells the server about: a block's, by its place, or one that is no block, by the channel its
     * clients play it on (a train's disc reader's; see MediaSource.Keyed). A channel's clients play it as soon as they
     * have it and stop it themselves (getting off the train), so the server tells them neither.
     */
    public sealed interface Target {
        StreamCodec<ByteBuf, Target> CODEC = ByteBufCodecs.VAR_INT.dispatch(target -> switch (target) {
            case Block ignored -> 0;
            case Channel ignored -> 1;
            case Mobile ignored -> 2;
            case Radio ignored -> 3;
        }, id -> switch (id) {
            case 0 -> Block.CODEC;
            case 1 -> Channel.CODEC;
            case 2 -> Mobile.CODEC;
            case 3 -> Radio.CODEC;
            default -> throw new IllegalArgumentException("Unknown stream target " + id);
        });

        /** What tells its listener to play what it has loaded, from {@code seconds} in; null for none. */
        @Nullable
        CustomPacketPayload sync(float seconds);

        /** What tells its listener it stopped; null for none. */
        @Nullable
        CustomPacketPayload stop();

        /** The emitter at {@code pos} as it plays the source at {@code source}: one linked to a mixer plays several. */
        record Block(BlockPos pos, BlockPos source) implements Target {
            static final StreamCodec<ByteBuf, Block> CODEC = StreamCodec.composite(
                    BlockPos.STREAM_CODEC, Block::pos,
                    BlockPos.STREAM_CODEC, Block::source,
                    Block::new);

            @Override
            public CustomPacketPayload sync(float seconds) {
                return new SyncAtBlock(pos, source, seconds);
            }

            @Override
            public CustomPacketPayload stop() {
                return new StopAtBlock(pos, source);
            }
        }

        record Channel(String id) implements Target {
            static final StreamCodec<ByteBuf, Channel> CODEC = ByteBufCodecs.STRING_UTF8.map(Channel::new, Channel::id);

            @Override
            @Nullable
            public CustomPacketPayload sync(float seconds) {
                return null;
            }

            @Override
            @Nullable
            public CustomPacketPayload stop() {
                return null;
            }
        }

        record Mobile(UUID id) implements Target {
            static final StreamCodec<ByteBuf, Mobile> CODEC = UUIDUtil.STREAM_CODEC.map(Mobile::new, Mobile::id);

            @Override
            public CustomPacketPayload sync(float seconds) {
                return new MovingBroadcastPackets.Sync(id, seconds);
            }

            @Override
            public CustomPacketPayload stop() {
                return new MovingBroadcastPackets.Stop(id);
            }
        }

        /** The radio transmitter at {@code pos} as it sends the source at {@code source} to the receivers tuned to it. */
        record Radio(BlockPos pos, BlockPos source) implements Target {
            public static final StreamCodec<ByteBuf, Radio> CODEC = StreamCodec.composite(
                    BlockPos.STREAM_CODEC, Radio::pos,
                    BlockPos.STREAM_CODEC, Radio::source,
                    Radio::new);

            @Override
            public CustomPacketPayload sync(float seconds) {
                return new RadioPackets.Sync(this, seconds);
            }

            @Override
            public CustomPacketPayload stop() {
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
                              Streams.Sound sound, Optional<Streams.Video> video, long load) implements CustomPacketPayload {
        public static final Type<PlayAtBlock> TYPE = new Type<>(CreateMediaSystems.id("play_at_block"));
        public static final StreamCodec<ByteBuf, PlayAtBlock> CODEC = NeoForgeStreamCodecs.composite(
                ByteBufCodecs.STRING_UTF8, PlayAtBlock::url,
                BlockPos.STREAM_CODEC, PlayAtBlock::pos,
                ByteBufCodecs.FLOAT, PlayAtBlock::startSeconds,
                EmitterRange.STREAM_CODEC, PlayAtBlock::range,
                Streams.Sound.CODEC, PlayAtBlock::sound,
                ByteBufCodecs.optional(Streams.Video.CODEC), PlayAtBlock::video,
                ByteBufCodecs.VAR_LONG, PlayAtBlock::load,
                PlayAtBlock::new);

        @Override
        public Type<PlayAtBlock> type() {
            return TYPE;
        }
    }

    /**
     * Server → client: the stream of the source at {@code source} from the block at {@code pos} keeps playing with
     * new range and volume.
     */
    public record RetuneAtBlock(BlockPos pos, BlockPos source, EmitterRange range) implements CustomPacketPayload {
        public static final Type<RetuneAtBlock> TYPE = new Type<>(CreateMediaSystems.id("retune_at_block"));
        public static final StreamCodec<ByteBuf, RetuneAtBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RetuneAtBlock::pos,
                BlockPos.STREAM_CODEC, RetuneAtBlock::source,
                EmitterRange.STREAM_CODEC, RetuneAtBlock::range,
                RetuneAtBlock::new);

        @Override
        public Type<RetuneAtBlock> type() {
            return TYPE;
        }
    }

    /**
     * Client → server: the stream of the emitter {@code target} is loaded here, its track {@code duration} seconds long
     * (0 if unknown; see Streams#started); a block's waits paused until SyncAtBlock says to play it.
     */
    public record Started(Target target, float duration) implements CustomPacketPayload {
        public static final Type<Started> TYPE = new Type<>(CreateMediaSystems.id("started_at_block"));
        public static final StreamCodec<ByteBuf, Started> CODEC = StreamCodec.composite(
                Target.CODEC, Started::target,
                ByteBufCodecs.FLOAT, Started::duration,
                Started::new);

        @Override
        public Type<Started> type() {
            return TYPE;
        }
    }

    /**
     * Server → client: play the stream of the source at {@code source} from the block at {@code pos} that Started
     * said was loaded, from {@code seconds} in: the top, once every listener of a fresh track has it, or where it is,
     * for one that loaded it later or joined it playing (see Streams#started).
     */
    public record SyncAtBlock(BlockPos pos, BlockPos source, float seconds) implements CustomPacketPayload {
        public static final Type<SyncAtBlock> TYPE = new Type<>(CreateMediaSystems.id("sync_at_block"));
        public static final StreamCodec<ByteBuf, SyncAtBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SyncAtBlock::pos,
                BlockPos.STREAM_CODEC, SyncAtBlock::source,
                ByteBufCodecs.FLOAT, SyncAtBlock::seconds,
                SyncAtBlock::new);

        @Override
        public Type<SyncAtBlock> type() {
            return TYPE;
        }
    }

    /** Server → client: the block at {@code pos} stopped streaming the source at {@code source}. */
    public record StopAtBlock(BlockPos pos, BlockPos source) implements CustomPacketPayload {
        public static final Type<StopAtBlock> TYPE = new Type<>(CreateMediaSystems.id("stop_at_block"));
        public static final StreamCodec<ByteBuf, StopAtBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, StopAtBlock::pos,
                BlockPos.STREAM_CODEC, StopAtBlock::source,
                StopAtBlock::new);

        @Override
        public Type<StopAtBlock> type() {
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
        public static final StreamCodec<ByteBuf, PathOcclusion> CODEC = StreamCodec.of(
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
    public record OcclusionAtBlock(BlockPos pos, BlockPos source, PathOcclusion occlusion) implements CustomPacketPayload {
        public static final Type<OcclusionAtBlock> TYPE = new Type<>(CreateMediaSystems.id("occlusion_at_block"));
        public static final StreamCodec<ByteBuf, OcclusionAtBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OcclusionAtBlock::pos,
                BlockPos.STREAM_CODEC, OcclusionAtBlock::source,
                PathOcclusion.CODEC, OcclusionAtBlock::occlusion,
                OcclusionAtBlock::new);

        @Override
        public Type<OcclusionAtBlock> type() {
            return TYPE;
        }
    }

    /**
     * Client → server: {@code downloaded} (0..1) of the video {@code url} the source at {@code pos} plays is kept on
     * that client (see VideoSource#downloaded).
     */
    public record DownloadedAtBlock(BlockPos pos, String url, float downloaded) implements CustomPacketPayload {
        public static final Type<DownloadedAtBlock> TYPE = new Type<>(CreateMediaSystems.id("downloaded_at_block"));
        public static final StreamCodec<ByteBuf, DownloadedAtBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, DownloadedAtBlock::pos,
                ByteBufCodecs.STRING_UTF8, DownloadedAtBlock::url,
                ByteBufCodecs.FLOAT, DownloadedAtBlock::downloaded,
                DownloadedAtBlock::new);

        @Override
        public Type<DownloadedAtBlock> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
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
