package org.haruyq.mediasystems.platform;

//? if >=1.21 {
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
//?}

/**
 * Version- and loader-neutral network packet interface.
 * On MC 1.21.1, extends {@link CustomPacketPayload} directly so packets require zero wrapper allocation.
 * On MC 1.20.1, the {@code extends CustomPacketPayload} clause and {@link #type()} bridge are removed via Stonecutter.
 */
//? if >=1.21 {
public interface MsPacket extends CustomPacketPayload {
    PacketType<?> packetType();

    @Override
    default Type<? extends CustomPacketPayload> type() {
        return packetType().vanillaType();
    }
}
//?} else {
/*public interface MsPacket {
    PacketType<?> packetType();
}*/
//?}
