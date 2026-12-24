package org.haruyq.mediasystems.platform;

//? if >=1.21 {
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
//?}
import net.minecraft.resources.ResourceLocation;

/**
 * Packet channel identifier and class token (replaces MC 1.21's {@code CustomPacketPayload.Type<P>}).
 * Carries {@link #packetClass()} so MC 1.20.1 Forge {@code SimpleChannel} can register packets cleanly.
 */
public final class PacketType<P extends MsPacket> {
    private final ResourceLocation id;
    private final Class<P> packetClass;
    //? if >=1.21 {
    private final CustomPacketPayload.Type<P> vanillaType;
    //?}

    public PacketType(ResourceLocation id, Class<P> packetClass) {
        this.id = id;
        this.packetClass = packetClass;
        //? if >=1.21 {
        this.vanillaType = new CustomPacketPayload.Type<>(id);
        //?}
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

    //? if >=1.21 {
    public CustomPacketPayload.Type<P> vanillaType() {
        return vanillaType;
    }
    //?}
}
