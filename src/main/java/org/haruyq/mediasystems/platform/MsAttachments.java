package org.haruyq.mediasystems.platform;

import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Loader-agnostic data attachments for {@link BlockEntity}, {@link LevelChunk}, and {@link Player}.
 * Backed by NeoForge {@code AttachmentType} on 1.21.1 NeoForge, Fabric Data Attachment API on 1.21.1 Fabric,
 * and lightweight duck mixins on MC 1.20.1 targets.
 */
public final class MsAttachments {
    /** Handle to a registered attachment type. */
    public interface Key<T> {
        String name();
    }

    /** Custom NBT serializer with access to the owning holder (used for legacy jukebox bounds migration). */
    public interface Serializer<T> {
        T read(Object holder, Tag tag);

        Tag write(T value);
    }

    public interface Backend {
        <T> Key<T> registerTransient(String name, Supplier<T> defaultValue);

        <T> Key<T> registerPersistent(String name, Supplier<T> defaultValue, Codec<T> codec);

        <T> Key<T> registerPersistentCustom(String name, Supplier<T> defaultValue, Serializer<T> serializer);

        <T> Key<T> registerSyncedPersistent(String name, Supplier<T> defaultValue, Codec<T> codec,
                                            StreamCodec<ByteBuf, T> syncCodec);

        <T> T get(BlockEntity holder, Key<T> key);

        <T> Optional<T> getExisting(BlockEntity holder, Key<T> key);

        <T> boolean has(BlockEntity holder, Key<T> key);

        <T> void set(BlockEntity holder, Key<T> key, T value);

        <T> void remove(BlockEntity holder, Key<T> key);

        <T> T get(LevelChunk holder, Key<T> key);

        <T> Optional<T> getExisting(LevelChunk holder, Key<T> key);

        <T> void set(LevelChunk holder, Key<T> key, T value);

        <T> void remove(LevelChunk holder, Key<T> key);

        <T> T get(Player holder, Key<T> key);

        <T> void set(Player holder, Key<T> key, T value);

        <T> void remove(Player holder, Key<T> key);
    }

    private MsAttachments() {
    }

    private static Backend backend() {
        return MsPlatform.services().attachments();
    }

    public static <T> Key<T> registerTransient(String name, Supplier<T> defaultValue) {
        return backend().registerTransient(name, defaultValue);
    }

    public static <T> Key<T> registerPersistent(String name, Supplier<T> defaultValue, Codec<T> codec) {
        return backend().registerPersistent(name, defaultValue, codec);
    }

    public static <T> Key<T> registerPersistentCustom(String name, Supplier<T> defaultValue,
                                                      BiFunction<Object, Tag, T> read, Function<T, Tag> write) {
        return backend().registerPersistentCustom(name, defaultValue, new Serializer<>() {
            @Override
            public T read(Object holder, Tag tag) {
                return read.apply(holder, tag);
            }

            @Override
            public Tag write(T value) {
                return write.apply(value);
            }
        });
    }

    public static <T> Key<T> registerSyncedPersistent(String name, Supplier<T> defaultValue, Codec<T> codec,
                                                      StreamCodec<ByteBuf, T> syncCodec) {
        return backend().registerSyncedPersistent(name, defaultValue, codec, syncCodec);
    }

    public static <T> T get(BlockEntity holder, Key<T> key) {
        return backend().get(holder, key);
    }

    public static <T> Optional<T> getExisting(BlockEntity holder, Key<T> key) {
        return backend().getExisting(holder, key);
    }

    public static <T> boolean has(BlockEntity holder, Key<T> key) {
        return backend().has(holder, key);
    }

    public static <T> void set(BlockEntity holder, Key<T> key, T value) {
        backend().set(holder, key, value);
    }

    public static <T> void remove(BlockEntity holder, Key<T> key) {
        backend().remove(holder, key);
    }

    public static <T> T get(LevelChunk holder, Key<T> key) {
        return backend().get(holder, key);
    }

    public static <T> Optional<T> getExisting(LevelChunk holder, Key<T> key) {
        return backend().getExisting(holder, key);
    }

    public static <T> void set(LevelChunk holder, Key<T> key, T value) {
        backend().set(holder, key, value);
    }

    public static <T> void remove(LevelChunk holder, Key<T> key) {
        backend().remove(holder, key);
    }

    public static <T> T get(Player holder, Key<T> key) {
        return backend().get(holder, key);
    }

    public static <T> void set(Player holder, Key<T> key, T value) {
        backend().set(holder, key, value);
    }

    public static <T> void remove(Player holder, Key<T> key) {
        backend().remove(holder, key);
    }
}
