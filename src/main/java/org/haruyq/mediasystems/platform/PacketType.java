package org.haruyq.mediasystems.platform;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Self-describing packet type metadata holding its channel ID, {@link PacketCodec}, and (on MC 1.21+)
 * cached vanilla {@link CustomPacketPayload.Type} and {@link StreamCodec}.
 */
public final class PacketType<P extends MsPacket> {
    private final ResourceLocation id;
    private final Class<P> packetClass;
    private final PacketCodec<? super RegistryFriendlyByteBuf, P> codec;
    private final CustomPacketPayload.Type<P> vanillaType;
    private final StreamCodec<RegistryFriendlyByteBuf, P> vanillaCodec;

    public PacketType(ResourceLocation id, Class<P> packetClass, PacketCodec<? super RegistryFriendlyByteBuf, P> codec) {
        this.id = id;
        this.packetClass = packetClass;
        this.codec = codec;
        this.vanillaType = new CustomPacketPayload.Type<>(id);
        this.vanillaCodec = StreamCodec.of(codec::encode, codec::decode);
    }

    public static <P extends MsPacket> PacketType<P> of(ResourceLocation id, Class<P> packetClass,
                                                        PacketCodec<? super RegistryFriendlyByteBuf, P> codec) {
        return new PacketType<>(id, packetClass, codec);
    }

    public ResourceLocation id() {
        return id;
    }

    public Class<P> packetClass() {
        return packetClass;
    }

    public PacketCodec<? super RegistryFriendlyByteBuf, P> codec() {
        return codec;
    }

    public CustomPacketPayload.Type<P> vanillaType() {
        return vanillaType;
    }

    public StreamCodec<RegistryFriendlyByteBuf, P> vanillaCodec() {
        return vanillaCodec;
    }
}
