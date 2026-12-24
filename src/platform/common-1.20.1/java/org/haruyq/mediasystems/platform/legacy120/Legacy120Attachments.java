package org.haruyq.mediasystems.platform.legacy120;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketCodecs;
import org.haruyq.mediasystems.platform.PacketType;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * MC 1.20.1 duck-interface implementation of {@link MsAttachments.Backend}, shared by 1.20.1 Forge and 1.20.1 Fabric.
 * Persists BlockEntity and LevelChunk attachments into NBT and syncs synced chunk attachments via {@link MsNetwork}.
 */
public final class Legacy120Attachments implements MsAttachments.Backend {
    public static final String NBT_KEY = "MediaSystemsAttachments";
    private static final Map<String, KeyImpl<?>> BY_NAME = new ConcurrentHashMap<>();
    private static final Map<Player, Map<String, Object>> PLAYER_ATTACHMENTS =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public <T> MsAttachments.Key<T> registerTransient(String name, Supplier<T> defaultValue) {
        KeyImpl<T> key = new KeyImpl<>(name, defaultValue, null, null, null);
        BY_NAME.put(name, key);
        return key;
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistent(String name, Supplier<T> defaultValue, Codec<T> codec) {
        KeyImpl<T> key = new KeyImpl<>(name, defaultValue, codec, null, null);
        BY_NAME.put(name, key);
        return key;
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistentCustom(
            String name, Supplier<T> defaultValue, MsAttachments.Serializer<T> serializer) {
        KeyImpl<T> key = new KeyImpl<>(name, defaultValue, null, serializer, null);
        BY_NAME.put(name, key);
        return key;
    }

    @Override
    public <T> MsAttachments.Key<T> registerSyncedPersistent(
            String name, Supplier<T> defaultValue, Codec<T> codec, PacketCodec<ByteBuf, T> syncCodec) {
        KeyImpl<T> key = new KeyImpl<>(name, defaultValue, codec, null, syncCodec);
        BY_NAME.put(name, key);
        return key;
    }

    @SuppressWarnings("unchecked")
    private static <T> KeyImpl<T> unwrap(MsAttachments.Key<T> key) {
        return (KeyImpl<T>) key;
    }

    private static Map<String, Object> mapOf(Object holder) {
        return ((AttachmentHolder) holder).mediaSystems$attachments();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(BlockEntity holder, MsAttachments.Key<T> key) {
        KeyImpl<T> impl = unwrap(key);
        return (T) mapOf(holder).computeIfAbsent(impl.name, k -> impl.defaultValue.get());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> getExisting(BlockEntity holder, MsAttachments.Key<T> key) {
        return Optional.ofNullable((T) mapOf(holder).get(key.name()));
    }

    @Override
    public <T> boolean has(BlockEntity holder, MsAttachments.Key<T> key) {
        return mapOf(holder).containsKey(key.name());
    }

    @Override
    public <T> void set(BlockEntity holder, MsAttachments.Key<T> key, T value) {
        mapOf(holder).put(key.name(), value);
        holder.setChanged();
    }

    @Override
    public <T> void remove(BlockEntity holder, MsAttachments.Key<T> key) {
        mapOf(holder).remove(key.name());
        holder.setChanged();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(LevelChunk holder, MsAttachments.Key<T> key) {
        KeyImpl<T> impl = unwrap(key);
        return (T) mapOf(holder).computeIfAbsent(impl.name, k -> impl.defaultValue.get());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> getExisting(LevelChunk holder, MsAttachments.Key<T> key) {
        return Optional.ofNullable((T) mapOf(holder).get(key.name()));
    }

    @Override
    public <T> void set(LevelChunk holder, MsAttachments.Key<T> key, T value) {
        KeyImpl<T> impl = unwrap(key);
        mapOf(holder).put(impl.name, value);
        holder.setUnsaved(true);
        if (impl.syncCodec != null && holder.getLevel() instanceof ServerLevel serverLevel) {
            MsNetwork.sendToChunk(serverLevel, holder.getPos(), encodeSync(holder.getPos(), impl, value));
        }
    }

    @Override
    public <T> void remove(LevelChunk holder, MsAttachments.Key<T> key) {
        KeyImpl<T> impl = unwrap(key);
        mapOf(holder).remove(impl.name());
        holder.setUnsaved(true);
        if (impl.syncCodec != null && holder.getLevel() instanceof ServerLevel serverLevel) {
            MsNetwork.sendToChunk(serverLevel, holder.getPos(),
                    new SyncChunkAttachment(holder.getPos().x, holder.getPos().z, impl.name, new byte[0], false));
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(Player holder, MsAttachments.Key<T> key) {
        KeyImpl<T> impl = unwrap(key);
        Map<String, Object> map = PLAYER_ATTACHMENTS.computeIfAbsent(holder, p -> new ConcurrentHashMap<>());
        return (T) map.computeIfAbsent(impl.name, k -> impl.defaultValue.get());
    }

    @Override
    public <T> void set(Player holder, MsAttachments.Key<T> key, T value) {
        PLAYER_ATTACHMENTS.computeIfAbsent(holder, p -> new ConcurrentHashMap<>()).put(key.name(), value);
    }

    @Override
    public <T> void remove(Player holder, MsAttachments.Key<T> key) {
        Map<String, Object> map = PLAYER_ATTACHMENTS.get(holder);
        if (map != null) {
            map.remove(key.name());
        }
    }

    /** Saves all persistent attachments on {@code holder} into {@code out} under {@link #NBT_KEY}. */
    public static void saveToTag(Object holder, CompoundTag out) {
        if (!(holder instanceof AttachmentHolder ah)) {
            return;
        }
        Map<String, Object> map = ah.mediaSystems$attachments();
        if (map.isEmpty()) {
            return;
        }
        CompoundTag data = new CompoundTag();
        for (var entry : map.entrySet()) {
            KeyImpl<?> key = BY_NAME.get(entry.getKey());
            if (key == null) continue;
            Tag encoded = encodeRaw(key, entry.getValue());
            if (encoded != null) {
                data.put(entry.getKey(), encoded);
            }
        }
        if (!data.isEmpty()) {
            out.put(NBT_KEY, data);
        }
    }

    /** Loads all persistent attachments for {@code holder} from {@code in} under {@link #NBT_KEY}. */
    public static void loadFromTag(Object holder, CompoundTag in) {
        if (!(holder instanceof AttachmentHolder ah) || !in.contains(NBT_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag data = in.getCompound(NBT_KEY);
        Map<String, Object> map = ah.mediaSystems$attachments();
        for (String name : data.getAllKeys()) {
            KeyImpl<?> key = BY_NAME.get(name);
            if (key == null) continue;
            Tag raw = data.get(name);
            if (raw == null) continue;
            Object decoded = decodeRaw(key, holder, raw);
            if (decoded != null) {
                map.put(name, decoded);
            }
        }
    }

    /** Syncs all synced chunk attachments present on {@code chunk} to {@code player}. */
    public static void syncChunkToPlayer(ServerPlayer player, LevelChunk chunk) {
        if (!(chunk instanceof AttachmentHolder ah)) {
            return;
        }
        Map<String, Object> map = ah.mediaSystems$attachments();
        if (map.isEmpty()) {
            return;
        }
        for (var entry : map.entrySet()) {
            KeyImpl<?> key = BY_NAME.get(entry.getKey());
            if (key != null && key.syncCodec != null) {
                MsNetwork.sendToPlayer(player, encodeSyncRaw(chunk.getPos(), key, entry.getValue()));
            }
        }
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToClient(SyncChunkAttachment.TYPE, SyncChunkAttachment.CODEC, (packet, ctx) -> {
            Player player = ctx.player();
            if (player == null) return;
            Level level = player.level();
            if (!level.isClientSide) return;
            LevelChunk chunk = level.getChunk(packet.chunkX, packet.chunkZ);
            if (!(chunk instanceof AttachmentHolder ah)) return;
            KeyImpl<?> key = BY_NAME.get(packet.keyName);
            if (key == null || key.syncCodec == null) return;
            if (!packet.present) {
                ah.mediaSystems$attachments().remove(key.name);
            } else {
                ByteBuf buf = Unpooled.wrappedBuffer(packet.data);
                try {
                    Object decoded = key.syncCodec.decode(buf);
                    if (decoded != null) {
                        ah.mediaSystems$attachments().put(key.name, decoded);
                    }
                } finally {
                    buf.release();
                }
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> SyncChunkAttachment encodeSyncRaw(ChunkPos pos, KeyImpl<T> key, Object value) {
        return encodeSync(pos, key, (T) value);
    }

    private static <T> SyncChunkAttachment encodeSync(ChunkPos pos, KeyImpl<T> key, T value) {
        ByteBuf buf = Unpooled.buffer();
        try {
            key.syncCodec.encode(buf, value);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return new SyncChunkAttachment(pos.x, pos.z, key.name, bytes, true);
        } finally {
            buf.release();
        }
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> Tag encodeRaw(KeyImpl<T> key, Object value) {
        if (key.serializer != null) {
            return key.serializer.write((T) value);
        }
        if (key.codec != null) {
            return key.codec.encodeStart(NbtOps.INSTANCE, (T) value).result().orElse(null);
        }
        return null;
    }

    @Nullable
    private static <T> Object decodeRaw(KeyImpl<T> key, Object holder, Tag tag) {
        if (key.serializer != null) {
            return key.serializer.read(holder, tag);
        }
        if (key.codec != null) {
            return key.codec.parse(NbtOps.INSTANCE, tag).result().orElse(null);
        }
        return null;
    }

    public record SyncChunkAttachment(int chunkX, int chunkZ, String keyName, byte[] data, boolean present)
            implements MsPacket {
        public static final PacketType<SyncChunkAttachment> TYPE =
                PacketType.of(MediaSystems.id("sync_chunk_attachment"), SyncChunkAttachment.class);
        public static final PacketCodec<ByteBuf, SyncChunkAttachment> CODEC = PacketCodec.of(
                (buf, p) -> {
                    PacketCodecs.VAR_INT.encode(buf, p.chunkX);
                    PacketCodecs.VAR_INT.encode(buf, p.chunkZ);
                    PacketCodecs.STRING_UTF8.encode(buf, p.keyName);
                    PacketCodecs.BYTE_ARRAY.encode(buf, p.data);
                    PacketCodecs.BOOL.encode(buf, p.present);
                },
                buf -> new SyncChunkAttachment(
                        PacketCodecs.VAR_INT.decode(buf),
                        PacketCodecs.VAR_INT.decode(buf),
                        PacketCodecs.STRING_UTF8.decode(buf),
                        PacketCodecs.BYTE_ARRAY.decode(buf),
                        PacketCodecs.BOOL.decode(buf)));

        @Override
        public PacketType<SyncChunkAttachment> packetType() {
            return TYPE;
        }
    }

    private static final class KeyImpl<T> implements MsAttachments.Key<T> {
        final String name;
        final Supplier<T> defaultValue;
        @Nullable final Codec<T> codec;
        @Nullable final MsAttachments.Serializer<T> serializer;
        @Nullable final PacketCodec<ByteBuf, T> syncCodec;

        KeyImpl(String name, Supplier<T> defaultValue, @Nullable Codec<T> codec,
                @Nullable MsAttachments.Serializer<T> serializer, @Nullable PacketCodec<ByteBuf, T> syncCodec) {
            this.name = name;
            this.defaultValue = defaultValue;
            this.codec = codec;
            this.serializer = serializer;
            this.syncCodec = syncCodec;
        }

        @Override
        public String name() {
            return name;
        }
    }
}
