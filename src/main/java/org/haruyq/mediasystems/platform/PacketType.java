package org.haruyq.mediasystems.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Packet channel identifier and class token (replaces MC 1.21's {@code CustomPacketPayload.Type<P>}).
 * Carries {@link #packetClass()} so MC 1.20.1 Forge {@code SimpleChannel} can register packets cleanly.
 */
public final class PacketType<P extends MsPacket> {
    private final ResourceLocation id;
    private final Class<P> packetClass;
    private final CustomPacketPayload.Type<P> vanillaType;

    public PacketType(ResourceLocation id, Class<P> packetClass) {
        this.id = id;
        this.packetClass = packetClass;
        this.vanillaType = new CustomPacketPayload.Type<>(id);
    }

    public static <P extends MsPacket> PacketType<P> of(ResourceLocation id, Class<P> packetClass) {
        return new PacketType<>(id, packetClass);
    }

    public ResourceLocation id() {
        return id;
    }

    public Class<P> packetClass() {
        return packetClass;
    }

    public CustomPacketPayload.Type<P> vanillaType() {
        return vanillaType;
    }
}
