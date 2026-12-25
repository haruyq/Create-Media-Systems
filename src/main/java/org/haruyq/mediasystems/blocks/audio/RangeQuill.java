package org.haruyq.mediasystems.blocks.audio;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.Optional;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastTowerBlock;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.stream.EmitterRange;
import org.haruyq.mediasystems.stream.MediaSource;
import org.haruyq.mediasystems.stream.MixBus;
import org.haruyq.mediasystems.stream.Link;
import org.haruyq.mediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public final class RangeQuill {
    /** Largest area side, so one jukebox can't make a whole region stream it. */
    public static final int MAX_SIZE = 256;

    /**
     * Reads a jukebox's saved range, migrating older absolute areas into coordinates relative to the jukebox.
     */
    static EmitterRange readJukeboxRange(Object holder, Tag tag) {
        EmitterRange range = EmitterRange.CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(EmitterRange.DEFAULT);
        if (range.area().isEmpty() && tag instanceof CompoundTag saved && saved.contains("area")
                && holder instanceof BlockEntity jukebox) {
            Optional<BoundingBox> placed = BoundingBox.CODEC.parse(NbtOps.INSTANCE, saved.get("area")).result();
            return new EmitterRange(placed.map(box -> relative(box, jukebox.getBlockPos())), range.volume());
        }
        return range;
    }

    static Tag writeJukeboxRange(EmitterRange range) {
        return org.haruyq.mediasystems.platform.MsCompat.getOrThrow(EmitterRange.CODEC.encodeStart(NbtOps.INSTANCE, range));
    }

    private RangeQuill() {
    }

    /**
     * Client → server: range quill saved a jukebox's volume, and its area unless {@code keepArea}.
     * An empty {@code area} (without {@code keepArea}) resets it to the default radius. The area is in place, in the
     * jukebox's block space; it is stored relative to the jukebox.
     */
    public record SetJukeboxSettings(BlockPos jukebox, Optional<BoundingBox> area, boolean keepArea, float volume)
            implements MsPacket {
        public static final PacketType<SetJukeboxSettings> TYPE = PacketType.of(MediaSystems.id("set_jukebox_settings"), SetJukeboxSettings.class);
        public static final PacketCodec<ByteBuf, SetJukeboxSettings> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetJukeboxSettings::jukebox,
                PacketCodecs.optional(PacketCodecs.fromCodec(BoundingBox.CODEC)), SetJukeboxSettings::area,
                PacketCodecs.BOOL, SetJukeboxSettings::keepArea,
                PacketCodecs.FLOAT, SetJukeboxSettings::volume,
                SetJukeboxSettings::new);

        @Override
        public PacketType<SetJukeboxSettings> packetType() {
            return TYPE;
        }
    }

    /** Client → server: range quill wants the current settings of the jukebox or speaker at {@code pos}. */
    public record QueryBlockSettings(BlockPos pos) implements MsPacket {
        public static final PacketType<QueryBlockSettings> TYPE = PacketType.of(MediaSystems.id("query_block_settings"), QueryBlockSettings.class);
        public static final PacketCodec<ByteBuf, QueryBlockSettings> CODEC =
                PacketCodecs.BLOCK_POS.map(QueryBlockSettings::new, QueryBlockSettings::pos);

        @Override
        public PacketType<QueryBlockSettings> packetType() {
            return TYPE;
        }
    }

    /** Server → client: a speaker's current source and volume, in reply to a query or after saving. */
    public record SpeakerInfo(BlockPos speaker, Optional<BlockPos> source, float volume, Streams.Channel channel)
            implements MsPacket {
        public static final PacketType<SpeakerInfo> TYPE = PacketType.of(MediaSystems.id("speaker_info"), SpeakerInfo.class);
        public static final PacketCodec<ByteBuf, SpeakerInfo> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SpeakerInfo::speaker,
                PacketCodecs.optional(PacketCodecs.BLOCK_POS), SpeakerInfo::source,
                PacketCodecs.FLOAT, SpeakerInfo::volume,
                Streams.Channel.CODEC, SpeakerInfo::channel,
                SpeakerInfo::new);

        @Override
        public PacketType<SpeakerInfo> packetType() {
            return TYPE;
        }
    }

    /**
     * Client → server: range quill saved a speaker's volume, linking it to {@code connectTo} if set (else keeping
     * its source), or unlinking it when {@code disconnect}.
     */
    public record SetSpeaker(BlockPos speaker, Optional<BlockPos> connectTo, boolean disconnect, float volume,
                             Streams.Channel channel) implements MsPacket {
        public static final PacketType<SetSpeaker> TYPE = PacketType.of(MediaSystems.id("set_speaker"), SetSpeaker.class);
        public static final PacketCodec<ByteBuf, SetSpeaker> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetSpeaker::speaker,
                PacketCodecs.optional(PacketCodecs.BLOCK_POS), SetSpeaker::connectTo,
                PacketCodecs.BOOL, SetSpeaker::disconnect,
                PacketCodecs.FLOAT, SetSpeaker::volume,
                Streams.Channel.CODEC, SetSpeaker::channel,
                SetSpeaker::new);

        @Override
        public PacketType<SetSpeaker> packetType() {
            return TYPE;
        }
    }

    /** Server → client: a jukebox's current settings, in reply to a query or after saving. */
    public record JukeboxSettingsInfo(BlockPos jukebox, EmitterRange settings) implements MsPacket {
        public static final PacketType<JukeboxSettingsInfo> TYPE = PacketType.of(MediaSystems.id("jukebox_settings_info"), JukeboxSettingsInfo.class);
        public static final PacketCodec<ByteBuf, JukeboxSettingsInfo> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, JukeboxSettingsInfo::jukebox,
                EmitterRange.STREAM_CODEC, JukeboxSettingsInfo::settings,
                JukeboxSettingsInfo::new);

        @Override
        public PacketType<JukeboxSettingsInfo> packetType() {
            return TYPE;
        }
    }

    @Nullable
    static BlockEntity quillTarget(ServerPlayer player, BlockPos pos) {
        return Reach.withQuill(player, AudioFeature.RANGE_QUILL.get(), pos, BlockEntity.class);
    }

    static void sendBlockSettings(ServerPlayer player, BlockPos pos) {
        BlockEntity target = quillTarget(player, pos);
        if (target instanceof JukeboxBlockEntity jukebox) {
            MsNetwork.sendToPlayer(player,
                    new JukeboxSettingsInfo(pos, MsAttachments.get(jukebox, AudioFeature.JUKEBOX_SETTINGS)));
        } else if (target instanceof SpeakerBlock.Entity speaker) {
            MsNetwork.sendToPlayer(player,
                    new SpeakerInfo(pos, speaker.source(), speaker.volume(), speaker.channel()));
        }
    }

    static void applySpeaker(ServerPlayer player, SetSpeaker payload) {
        if (!(quillTarget(player, payload.speaker()) instanceof SpeakerBlock.Entity speaker)) {
            return;
        }
        BlockPos source = payload.disconnect() ? null : payload.connectTo().or(speaker::source).orElse(null);
        if (source != null && !source.equals(speaker.source().orElse(null))
                && !Link.linkable(player, source, payload.speaker(), MediaSource.class)) {
            return;
        }
        // A tower broadcasts one source's track over its region: a mixer has none of its own.
        if (source != null && speaker instanceof BroadcastTowerBlock.Tower
                && player.level().getBlockEntity(source) instanceof MixBus) {
            player.displayClientMessage(Component.translatable("media_systems.line_mixer.no_tower")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        speaker.configure(player.serverLevel(), source, payload.volume(), payload.channel());
        if (source != null) {
            if (speaker instanceof BroadcastTowerBlock.Tower tower) {
                tower.rememberLinker(player);
            } else {
                CmsAdvancements.checkStereoSpeakers(player, player.serverLevel(), source);
            }
        }
        sendBlockSettings(player, payload.speaker());
        player.displayClientMessage(Component.translatable("media_systems.speaker.saved"), true);
    }

    static void applyJukeboxSettings(ServerPlayer player, SetJukeboxSettings payload) {
        if (!(quillTarget(player, payload.jukebox()) instanceof JukeboxBlockEntity jukebox)) {
            return;
        }
        boolean tooBig = payload.area().map(RangeQuill::tooBig).orElse(false);
        if (tooBig) {
            player.displayClientMessage(Component.translatable("media_systems.range.too_big", MAX_SIZE)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        Optional<BoundingBox> area = payload.keepArea() ? MsAttachments.get(jukebox, AudioFeature.JUKEBOX_SETTINGS).area()
                : payload.area().map(box -> relative(box, payload.jukebox()));
        MsAttachments.set(jukebox, AudioFeature.JUKEBOX_SETTINGS, new EmitterRange(area, payload.volume()));
        jukebox.setChanged();
        Jukeboxes.relay(player.serverLevel(), jukebox);
        sendBlockSettings(player, payload.jukebox());
        player.displayClientMessage(Component.translatable("media_systems.range.saved"), true);
    }

    /** Whether a side of {@code box} is over MAX_SIZE: counted in long, as BoundingBox's own spans overflow. */
    public static boolean tooBig(BoundingBox box) {
        return (long) box.maxX() - box.minX() >= MAX_SIZE || (long) box.maxY() - box.minY() >= MAX_SIZE
                || (long) box.maxZ() - box.minZ() >= MAX_SIZE;
    }

    /** {@code box}, given in place, as an area of the jukebox at {@code jukebox}. */
    static BoundingBox relative(BoundingBox box, BlockPos jukebox) {
        return box.moved(-jukebox.getX(), -jukebox.getY(), -jukebox.getZ());
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetJukeboxSettings.TYPE, SetJukeboxSettings.CODEC,
                (payload, context) -> applyJukeboxSettings((ServerPlayer) context.player(), payload));
        registrar.playToServer(QueryBlockSettings.TYPE, QueryBlockSettings.CODEC,
                (payload, context) -> sendBlockSettings((ServerPlayer) context.player(), payload.pos()));
        registrar.playToServer(SetSpeaker.TYPE, SetSpeaker.CODEC,
                (payload, context) -> applySpeaker((ServerPlayer) context.player(), payload));
        registrar.playToClient(SpeakerInfo.TYPE, SpeakerInfo.CODEC, (payload, context) -> RangeQuillHandler.onSpeakerInfo(payload));
        registrar.playToClient(JukeboxSettingsInfo.TYPE, JukeboxSettingsInfo.CODEC,
                (payload, context) -> RangeQuillHandler.onSettings(payload));
    }
}
