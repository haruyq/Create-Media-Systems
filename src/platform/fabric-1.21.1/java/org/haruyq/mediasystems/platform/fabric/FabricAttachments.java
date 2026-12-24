package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.PacketCodec;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** Fabric 1.21.1 implementation of {@link MsAttachments.Backend} backed by {@code fabric-data-attachment-api-v1}. */
public final class FabricAttachments implements MsAttachments.Backend {
    private static final List<KeyImpl<?>> PENDING = new ArrayList<>();
    private static boolean flushed;

    public static void registerAll() {
        List<KeyImpl<?>> snapshot;
        synchronized (PENDING) {
            flushed = true;
            snapshot = new ArrayList<>(PENDING);
        }
        for (KeyImpl<?> key : snapshot) {
            key.ensureRegistered();
        }
    }

    private static <T> MsAttachments.Key<T> register(String name, Supplier<AttachmentType<T>> factory) {
        KeyImpl<T> key = new KeyImpl<>(name, factory);
        synchronized (PENDING) {
            PENDING.add(key);
            if (flushed) {
                key.ensureRegistered();
            }
        }
        return key;
    }

    @Override
    public <T> MsAttachments.Key<T> registerTransient(String name, Supplier<T> defaultValue) {
        ResourceLocation id = MediaSystems.id(name);
        return register(name, () -> AttachmentRegistry.createDefaulted(id, defaultValue));
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistent(String name, Supplier<T> defaultValue, Codec<T> codec) {
        ResourceLocation id = MediaSystems.id(name);
        return register(name, () -> AttachmentRegistry.create(id, builder -> builder
                .initializer(defaultValue)
                .persistent(codec)));
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistentCustom(
            String name, Supplier<T> defaultValue, MsAttachments.Serializer<T> serializer) {
        ResourceLocation id = MediaSystems.id(name);
        Codec<T> tagCodec = Codec.PASSTHROUGH.xmap(
                dyn -> {
                    Tag tag = dyn.convert(NbtOps.INSTANCE).getValue();
                    T val = serializer.read(null, tag);
                    return val != null ? val : defaultValue.get();
                },
                value -> {
                    Tag out = serializer.write(value);
                    return new com.mojang.serialization.Dynamic<>(
                            NbtOps.INSTANCE, out != null ? out : new CompoundTag());
                });
        return register(name, () -> AttachmentRegistry.create(id, builder -> builder
                .initializer(defaultValue)
                .persistent(tagCodec)));
    }

    @Override
    public <T> MsAttachments.Key<T> registerSyncedPersistent(
            String name, Supplier<T> defaultValue, Codec<T> codec, PacketCodec<ByteBuf, T> syncCodec) {
        ResourceLocation id = MediaSystems.id(name);
        StreamCodec<ByteBuf, T> vanillaSync = StreamCodec.of(syncCodec::encode, syncCodec::decode);
        return register(name, () -> AttachmentRegistry.create(id, builder -> builder
                .initializer(defaultValue)
                .persistent(codec)
                .syncWith(vanillaSync, AttachmentSyncPredicate.all())));
    }

    @SuppressWarnings("unchecked")
    private static <T> AttachmentType<T> unwrap(MsAttachments.Key<T> key) {
        return ((KeyImpl<T>) key).type();
    }

    private static AttachmentTarget target(Object host) {
        return (AttachmentTarget) host;
    }

    @Override
    public <T> T get(BlockEntity holder, MsAttachments.Key<T> key) {
        return target(holder).getAttachedOrCreate(unwrap(key));
    }

    @Override
    public <T> Optional<T> getExisting(BlockEntity holder, MsAttachments.Key<T> key) {
        return Optional.ofNullable(target(holder).getAttached(unwrap(key)));
    }

    @Override
    public <T> boolean has(BlockEntity holder, MsAttachments.Key<T> key) {
        return target(holder).hasAttached(unwrap(key));
    }

    @Override
    public <T> void set(BlockEntity holder, MsAttachments.Key<T> key, T value) {
        target(holder).setAttached(unwrap(key), value);
        holder.setChanged();
    }

    @Override
    public <T> void remove(BlockEntity holder, MsAttachments.Key<T> key) {
        target(holder).removeAttached(unwrap(key));
        holder.setChanged();
    }

    @Override
    public <T> T get(LevelChunk holder, MsAttachments.Key<T> key) {
        return target(holder).getAttachedOrCreate(unwrap(key));
    }

    @Override
    public <T> Optional<T> getExisting(LevelChunk holder, MsAttachments.Key<T> key) {
        return Optional.ofNullable(target(holder).getAttached(unwrap(key)));
    }

    @Override
    public <T> void set(LevelChunk holder, MsAttachments.Key<T> key, T value) {
        target(holder).setAttached(unwrap(key), value);
        holder.setUnsaved(true);
    }

    @Override
    public <T> void remove(LevelChunk holder, MsAttachments.Key<T> key) {
        target(holder).removeAttached(unwrap(key));
        holder.setUnsaved(true);
    }

    @Override
    public <T> T get(Player holder, MsAttachments.Key<T> key) {
        return target(holder).getAttachedOrCreate(unwrap(key));
    }

    @Override
    public <T> void set(Player holder, MsAttachments.Key<T> key, T value) {
        target(holder).setAttached(unwrap(key), value);
    }

    @Override
    public <T> void remove(Player holder, MsAttachments.Key<T> key) {
        target(holder).removeAttached(unwrap(key));
    }

    private static final class KeyImpl<T> implements MsAttachments.Key<T> {
        private final String name;
        private final Supplier<AttachmentType<T>> factory;
        private AttachmentType<T> type;

        KeyImpl(String name, Supplier<AttachmentType<T>> factory) {
            this.name = name;
            this.factory = factory;
        }

        void ensureRegistered() {
            if (type == null) {
                type = factory.get();
            }
        }

        AttachmentType<T> type() {
            ensureRegistered();
            return type;
        }

        @Override
        public String name() {
            return name;
        }
    }
}
