package org.haruyq.mediasystems.platform;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.Utf8String;
import net.minecraft.network.VarInt;
import net.minecraft.network.VarLong;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Version- and loader-neutral primitive and Minecraft type {@link PacketCodec}s mirroring MC 1.21's
 * {@code ByteBufCodecs} and {@code *.STREAM_CODEC} constants.
 */
public final class PacketCodecs {
    private PacketCodecs() {
    }

    public static final PacketCodec<ByteBuf, Boolean> BOOL = PacketCodec.of(ByteBuf::writeBoolean, ByteBuf::readBoolean);
    public static final PacketCodec<ByteBuf, Byte> BYTE = PacketCodec.of((b, v) -> b.writeByte(v), ByteBuf::readByte);
    public static final PacketCodec<ByteBuf, Integer> INT = PacketCodec.of(ByteBuf::writeInt, ByteBuf::readInt);
    public static final PacketCodec<ByteBuf, Integer> VAR_INT = PacketCodec.of(VarInt::write, VarInt::read);
    public static final PacketCodec<ByteBuf, Long> VAR_LONG = PacketCodec.of(VarLong::write, VarLong::read);
    public static final PacketCodec<ByteBuf, Float> FLOAT = PacketCodec.of(ByteBuf::writeFloat, ByteBuf::readFloat);
    public static final PacketCodec<ByteBuf, Double> DOUBLE = PacketCodec.of(ByteBuf::writeDouble, ByteBuf::readDouble);
    public static final PacketCodec<ByteBuf, String> STRING_UTF8 = stringUtf8(32767);

    public static final PacketCodec<ByteBuf, BlockPos> BLOCK_POS = PacketCodec.of(
            (b, pos) -> b.writeLong(pos.asLong()),
            b -> BlockPos.of(b.readLong()));

    public static final PacketCodec<ByteBuf, UUID> UUID = PacketCodec.of(
            (b, id) -> {
                b.writeLong(id.getMostSignificantBits());
                b.writeLong(id.getLeastSignificantBits());
            },
            b -> new UUID(b.readLong(), b.readLong()));

    public static final PacketCodec<ByteBuf, ResourceLocation> RESOURCE_LOCATION =
            STRING_UTF8.map(ResourceLocation::parse, ResourceLocation::toString);

    public static final PacketCodec<ByteBuf, GlobalPos> GLOBAL_POS = PacketCodec.composite(
            RESOURCE_LOCATION.map(id -> ResourceKey.create(Registries.DIMENSION, id), ResourceKey::location),
            GlobalPos::dimension,
            BLOCK_POS,
            GlobalPos::pos,
            GlobalPos::of);

    public static final PacketCodec<ByteBuf, DyeColor> DYE_COLOR = idMapper(DyeColor::byId, DyeColor::getId);

    public static final PacketCodec<ByteBuf, CompoundTag> COMPOUND_TAG = PacketCodec.of(
            FriendlyByteBuf::writeNbt,
            buf -> {
                Tag tag = FriendlyByteBuf.readNbt(buf, NbtAccounter.create(2097152L));
                if (tag == null) return new CompoundTag();
                if (tag instanceof CompoundTag compound) return compound;
                throw new DecoderException("Not a compound tag: " + tag);
            });

    public static final PacketCodec<RegistryFriendlyByteBuf, Component> COMPONENT =
            PacketCodec.fromStreamCodec(ComponentSerialization.TRUSTED_STREAM_CODEC);

    public static final PacketCodec<RegistryFriendlyByteBuf, List<ItemStack>> ITEM_STACK_LIST =
            PacketCodec.fromStreamCodec(ItemStack.LIST_STREAM_CODEC);

    public static PacketCodec<ByteBuf, String> stringUtf8(int maxLength) {
        return PacketCodec.of((b, s) -> Utf8String.write(b, s, maxLength), b -> Utf8String.read(b, maxLength));
    }

    public static PacketCodec<ByteBuf, byte[]> byteArray(int maxSize) {
        return PacketCodec.of(
                (b, arr) -> {
                    if (arr.length > maxSize) {
                        throw new EncoderException("ByteArray with size " + arr.length + " is bigger than allowed " + maxSize);
                    }
                    VarInt.write(b, arr.length);
                    b.writeBytes(arr);
                },
                b -> {
                    int len = VarInt.read(b);
                    if (len > maxSize) {
                        throw new DecoderException("ByteArray with size " + len + " is bigger than allowed " + maxSize);
                    }
                    byte[] arr = new byte[len];
                    b.readBytes(arr);
                    return arr;
                });
    }

    public static <T> PacketCodec<ByteBuf, T> idMapper(IntFunction<T> byId, ToIntFunction<T> toId) {
        return PacketCodec.of((b, v) -> VarInt.write(b, toId.applyAsInt(v)), b -> byId.apply(VarInt.read(b)));
    }

    public static <B extends ByteBuf, V> PacketCodec<B, Optional<V>> optional(PacketCodec<B, V> codec) {
        return PacketCodec.of(
                (b, opt) -> {
                    if (opt.isPresent()) {
                        b.writeBoolean(true);
                        codec.encode(b, opt.get());
                    } else {
                        b.writeBoolean(false);
                    }
                },
                b -> b.readBoolean() ? Optional.of(codec.decode(b)) : Optional.empty());
    }

    public static <B extends ByteBuf, V> PacketCodec.UnaryOp<B, V, List<V>> list() {
        return list(Integer.MAX_VALUE);
    }

    public static <B extends ByteBuf, V> PacketCodec.UnaryOp<B, V, List<V>> list(int maxSize) {
        return codec -> collection(ArrayList::new, codec, maxSize);
    }

    public static <B extends ByteBuf, V, C extends Collection<V>> PacketCodec.UnaryOp<B, V, C> collection(
            IntFunction<C> factory) {
        return codec -> collection(factory, codec, Integer.MAX_VALUE);
    }

    public static <B extends ByteBuf, V, C extends Collection<V>> PacketCodec<B, C> collection(
            IntFunction<C> factory, PacketCodec<? super B, V> elementCodec, int maxSize) {
        return PacketCodec.of(
                (b, col) -> {
                    if (col.size() > maxSize) {
                        throw new EncoderException("Collection size " + col.size() + " exceeds max " + maxSize);
                    }
                    VarInt.write(b, col.size());
                    for (V elem : col) {
                        elementCodec.encode(b, elem);
                    }
                },
                b -> {
                    int size = VarInt.read(b);
                    if (size > maxSize) {
                        throw new DecoderException("Collection size " + size + " exceeds max " + maxSize);
                    }
                    C col = factory.apply(Math.min(size, 65536));
                    for (int i = 0; i < size; i++) {
                        col.add(elementCodec.decode(b));
                    }
                    return col;
                });
    }

    public static <T> PacketCodec<ByteBuf, T> fromCodec(Codec<T> codec) {
        return PacketCodec.of(
                (b, val) -> {
                    Tag tag = codec.encodeStart(NbtOps.INSTANCE, val)
                            .getOrThrow(msg -> new EncoderException("Failed to encode: " + msg + " " + val));
                    FriendlyByteBuf.writeNbt(b, tag);
                },
                b -> {
                    Tag tag = FriendlyByteBuf.readNbt(b, NbtAccounter.create(2097152L));
                    return codec.parse(NbtOps.INSTANCE, tag)
                            .getOrThrow(msg -> new DecoderException("Failed to decode: " + msg + " " + tag));
                });
    }
}
