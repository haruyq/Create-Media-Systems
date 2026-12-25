package org.haruyq.mediasystems.platform.neoforge;

import java.util.Optional;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.PacketCodec;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

final class NeoForgeAttachments implements MsAttachments.Backend {
    private final DeferredRegister<AttachmentType<?>> register = NeoForgePlatformServices.track(
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MediaSystems.MOD_ID));

    private record NeoKey<T>(String name, Supplier<AttachmentType<T>> type) implements MsAttachments.Key<T> {
    }

    @SuppressWarnings("unchecked")
    private static <T> Supplier<AttachmentType<T>> unwrap(MsAttachments.Key<T> key) {
        return ((NeoKey<T>) key).type();
    }

    @Override
    public <T> MsAttachments.Key<T> registerTransient(String name, Supplier<T> defaultValue) {
        Supplier<AttachmentType<T>> type = register.register(name, () -> AttachmentType.builder(defaultValue).build());
        return new NeoKey<>(name, type);
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistent(String name, Supplier<T> defaultValue, Codec<T> codec) {
        Supplier<AttachmentType<T>> type = register.register(name,
                () -> AttachmentType.builder(defaultValue).serialize(codec).build());
        return new NeoKey<>(name, type);
    }

    @Override
    public <T> MsAttachments.Key<T> registerPersistentCustom(String name, Supplier<T> defaultValue,
                                                             MsAttachments.Serializer<T> serializer) {
        IAttachmentSerializer<Tag, T> neoSerializer = new IAttachmentSerializer<>() {
            @Override
            public T read(IAttachmentHolder holder, Tag tag, HolderLookup.Provider provider) {
                return serializer.read(holder, tag);
            }

            @Override
            public Tag write(T value, HolderLookup.Provider provider) {
                return serializer.write(value);
            }
        };
        Supplier<AttachmentType<T>> type = register.register(name,
                () -> AttachmentType.builder(defaultValue).serialize(neoSerializer).build());
        return new NeoKey<>(name, type);
    }

    @Override
    public <T> MsAttachments.Key<T> registerSyncedPersistent(String name, Supplier<T> defaultValue, Codec<T> codec,
                                                             PacketCodec<ByteBuf, T> syncCodec) {
        StreamCodec<ByteBuf, T> vanilla = syncCodec.toStreamCodec();
        Supplier<AttachmentType<T>> type = register.register(name,
                () -> AttachmentType.builder(defaultValue).serialize(codec).sync(vanilla).build());
        return new NeoKey<>(name, type);
    }

    @Override
    public <T> T get(BlockEntity holder, MsAttachments.Key<T> key) {
        return holder.getData(unwrap(key));
    }

    @Override
    public <T> Optional<T> getExisting(BlockEntity holder, MsAttachments.Key<T> key) {
        return holder.getExistingData(unwrap(key));
    }

    @Override
    public <T> boolean has(BlockEntity holder, MsAttachments.Key<T> key) {
        return holder.hasData(unwrap(key));
    }

    @Override
    public <T> void set(BlockEntity holder, MsAttachments.Key<T> key, T value) {
        holder.setData(unwrap(key), value);
    }

    @Override
    public <T> void remove(BlockEntity holder, MsAttachments.Key<T> key) {
        holder.removeData(unwrap(key));
    }

    @Override
    public <T> T get(LevelChunk holder, MsAttachments.Key<T> key) {
        return holder.getData(unwrap(key));
    }

    @Override
    public <T> Optional<T> getExisting(LevelChunk holder, MsAttachments.Key<T> key) {
        return holder.getExistingData(unwrap(key));
    }

    @Override
    public <T> void set(LevelChunk holder, MsAttachments.Key<T> key, T value) {
        holder.setData(unwrap(key), value);
    }

    @Override
    public <T> void remove(LevelChunk holder, MsAttachments.Key<T> key) {
        holder.removeData(unwrap(key));
    }

    @Override
    public <T> T get(Player holder, MsAttachments.Key<T> key) {
        return holder.getData(unwrap(key));
    }

    @Override
    public <T> void set(Player holder, MsAttachments.Key<T> key, T value) {
        holder.setData(unwrap(key), value);
    }

    @Override
    public <T> void remove(Player holder, MsAttachments.Key<T> key) {
        holder.removeData(unwrap(key));
    }
}
