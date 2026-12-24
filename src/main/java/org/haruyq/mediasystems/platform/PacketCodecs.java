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
//? if >=1.21 {
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.Utf8String;
import net.minecraft.network.VarInt;
import net.minecraft.network.VarLong;
import net.minecraft.network.chat.ComponentSerialization;
//?}
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;

/**
 * Version- and loader-neutral primitive and Minecraft type {@link PacketCodec}s mirroring MC 1.21's
 * {@code ByteBufCodecs} and {@code *.STREAM_CODEC} constants.
 */
public final class PacketCodecs {
    private PacketCodecs() {
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        //? if >=1.21 {
        VarInt.write(buf, value);
        //?} else {
        /*int v = value;
        while ((v & -128) != 0) {
            buf.writeByte(v & 127 | 128);
            v >>>= 7;
        }
        buf.writeByte(v);*/
        //?}
    }

    private static int readVarInt(ByteBuf buf) {
        //? if >=1.21 {
        return VarInt.read(buf);
        //?} else {
        /*int out = 0;
        int shift = 0;
        byte b;
        do {
            b = buf.readByte();
            out |= (b & 127) << shift++ * 7;
            if (shift > 5) throw new DecoderException("VarInt too big");
        } while ((b & 128) == 128);
        return out;*/
        //?}
    }

    private static void writeVarLong(ByteBuf buf, long value) {
        //? if >=1.21 {
        VarLong.write(buf, value);
        //?} else {
        /*long v = value;
        while ((v & -128L) != 0L) {
            buf.writeByte((int) (v & 127L) | 128);
            v >>>= 7;
        }
        buf.writeByte((int) v);*/
        //?}
    }

    private static long readVarLong(ByteBuf buf) {
        //? if >=1.21 {
        return VarLong.read(buf);
        //?} else {
        /*long out = 0L;
        int shift = 0;
        byte b;
        do {
            b = buf.readByte();
            out |= (long) (b & 127) << shift++ * 7;
            if (shift > 10) throw new DecoderException("VarLong too big");
        } while ((b & 128) == 128);
        return out;*/
        //?}
    }

    public static final PacketCodec<ByteBuf, Boolean> BOOL = PacketCodec.of(ByteBuf::writeBoolean, ByteBuf::readBoolean);
    public static final PacketCodec<ByteBuf, Byte> BYTE = PacketCodec.of((b, v) -> b.writeByte(v), ByteBuf::readByte);
    public static final PacketCodec<ByteBuf, Integer> INT = PacketCodec.of(ByteBuf::writeInt, ByteBuf::readInt);
    public static final PacketCodec<ByteBuf, Integer> VAR_INT = PacketCodec.of(PacketCodecs::writeVarInt, PacketCodecs::readVarInt);
    public static final PacketCodec<ByteBuf, Long> VAR_LONG = PacketCodec.of(PacketCodecs::writeVarLong, PacketCodecs::readVarLong);
    public static final PacketCodec<ByteBuf, Float> FLOAT = PacketCodec.of(ByteBuf::writeFloat, ByteBuf::readFloat);
    public static final PacketCodec<ByteBuf, Double> DOUBLE = PacketCodec.of(ByteBuf::writeDouble, ByteBuf::readDouble);
    public static final PacketCodec<ByteBuf, String> STRING_UTF8 = stringUtf8(32767);
    public static final PacketCodec<ByteBuf, byte[]> BYTE_ARRAY = byteArray(Integer.MAX_VALUE);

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
            STRING_UTF8.map(MsCompat::parseId, ResourceLocation::toString);

    public static final PacketCodec<ByteBuf, GlobalPos> GLOBAL_POS = PacketCodec.composite(
            RESOURCE_LOCATION.map(id -> ResourceKey.create(Registries.DIMENSION, id), ResourceKey::location),
            GlobalPos::dimension,
            BLOCK_POS,
            GlobalPos::pos,
            GlobalPos::of);

    public static final PacketCodec<ByteBuf, DyeColor> DYE_COLOR = idMapper(DyeColor::byId, DyeColor::getId);

    public static final PacketCodec<ByteBuf, CompoundTag> COMPOUND_TAG = PacketCodec.of(
            //? if >=1.21 {
            FriendlyByteBuf::writeNbt,
            buf -> {
                Tag tag = FriendlyByteBuf.readNbt(buf, NbtAccounter.create(2097152L));
                if (tag == null) return new CompoundTag();
                if (tag instanceof CompoundTag compound) return compound;
                throw new DecoderException("Not a compound tag: " + tag);
            }
            //?} else {
            /*(b, tag) -> new FriendlyByteBuf(b).writeNbt(tag),
            b -> {
                CompoundTag tag = new FriendlyByteBuf(b).readNbt(new NbtAccounter(2097152L));
                return tag == null ? new CompoundTag() : tag;
            }*/
            //?}
    );

    //? if >=1.21 {
    public static final PacketCodec<RegistryFriendlyByteBuf, Component> COMPONENT =
            PacketCodec.fromStreamCodec(ComponentSerialization.TRUSTED_STREAM_CODEC);

    public static final PacketCodec<RegistryFriendlyByteBuf, List<ItemStack>> ITEM_STACK_LIST =
            PacketCodec.fromStreamCodec(ItemStack.LIST_STREAM_CODEC);
    //?} else {
    /*public static final PacketCodec<FriendlyByteBuf, Component> COMPONENT = PacketCodec.of(
            FriendlyByteBuf::writeComponent,
            FriendlyByteBuf::readComponent);

    public static final PacketCodec<FriendlyByteBuf, List<ItemStack>> ITEM_STACK_LIST = PacketCodec.of(
            (buf, list) -> buf.writeCollection(list, FriendlyByteBuf::writeItem),
            buf -> buf.readList(FriendlyByteBuf::readItem));*/
    //?}

    public static PacketCodec<ByteBuf, String> stringUtf8(int maxLength) {
        //? if >=1.21 {
        return PacketCodec.of((b, s) -> Utf8String.write(b, s, maxLength), b -> Utf8String.read(b, maxLength));
        //?} else {
        /*return PacketCodec.of((b, s) -> new FriendlyByteBuf(b).writeUtf(s, maxLength),
                b -> new FriendlyByteBuf(b).readUtf(maxLength));*/
        //?}
    }

    public static PacketCodec<ByteBuf, byte[]> byteArray(int maxSize) {
        return PacketCodec.of(
                (b, arr) -> {
                    if (arr.length > maxSize) {
                        throw new EncoderException("ByteArray with size " + arr.length + " is bigger than allowed " + maxSize);
                    }
                    writeVarInt(b, arr.length);
                    b.writeBytes(arr);
                },
                b -> {
                    int len = readVarInt(b);
                    if (len > maxSize) {
                        throw new DecoderException("ByteArray with size " + len + " is bigger than allowed " + maxSize);
                    }
                    byte[] arr = new byte[len];
                    b.readBytes(arr);
                    return arr;
                });
    }

    public static <T> PacketCodec<ByteBuf, T> idMapper(IntFunction<T> byId, ToIntFunction<T> toId) {
        return PacketCodec.of((b, v) -> writeVarInt(b, toId.applyAsInt(v)), b -> byId.apply(readVarInt(b)));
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
                    writeVarInt(b, col.size());
                    for (V elem : col) {
                        elementCodec.encode(b, elem);
                    }
                },
                b -> {
                    int size = readVarInt(b);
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
                    //? if >=1.21 {
                    Tag tag = codec.encodeStart(NbtOps.INSTANCE, val)
                            .getOrThrow(msg -> new EncoderException("Failed to encode: " + msg + " " + val));
                    FriendlyByteBuf.writeNbt(b, tag);
                    //?} else {
                    /*Tag tag = codec.encodeStart(NbtOps.INSTANCE, val)
                            .getOrThrow(false, msg -> { throw new EncoderException("Failed to encode: " + msg + " " + val); });
                    CompoundTag wrapper = new CompoundTag();
                    wrapper.put("v", tag);
                    new FriendlyByteBuf(b).writeNbt(wrapper);*/
                    //?}
                },
                b -> {
                    //? if >=1.21 {
                    Tag tag = FriendlyByteBuf.readNbt(b, NbtAccounter.create(2097152L));
                    return codec.parse(NbtOps.INSTANCE, tag)
                            .getOrThrow(msg -> new DecoderException("Failed to decode: " + msg + " " + tag));
                    //?} else {
                    /*CompoundTag wrapper = new FriendlyByteBuf(b).readNbt(new NbtAccounter(2097152L));
                    Tag tag = wrapper == null ? null : wrapper.get("v");
                    return codec.parse(NbtOps.INSTANCE, tag)
                            .getOrThrow(false, msg -> { throw new DecoderException("Failed to decode: " + msg + " " + tag); });*/
                    //?}
                });
    }
}
