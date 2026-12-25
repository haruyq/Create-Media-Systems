package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketType;
import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/** Client-only Fabric 1.20.1 networking helpers (isolated so dedicated servers never load client classes). */
final class FabricClientNetwork {
    private static final List<Runnable> PENDING_RECEIVERS = new ArrayList<>();
    private static boolean clientInitialized;

    private FabricClientNetwork() {
    }

    static synchronized void flushClientReceivers() {
        clientInitialized = true;
        for (Runnable task : PENDING_RECEIVERS) {
            task.run();
        }
        PENDING_RECEIVERS.clear();
    }

    static synchronized <P extends MsPacket> void registerReceiver(
            PacketType<P> type,
            PacketCodec<? super FriendlyByteBuf, P> codec,
            BiConsumer<P, MsNetwork.ClientContext> handler,
            boolean networkThread) {
        Runnable register = () -> ClientPlayNetworking.registerGlobalReceiver(
                type.id(), (client, netHandler, buf, responseSender) -> {
                    P decoded = codec.decode(buf);
                    MsNetwork.ClientContext ctx = new MsNetwork.ClientContext() {
                        @Override @Nullable public Player player() { return client.player; }
                        @Override public void enqueueWork(Runnable task) { client.execute(task); }
                    };
                    if (networkThread) {
                        handler.accept(decoded, ctx);
                    } else {
                        client.execute(() -> handler.accept(decoded, ctx));
                    }
                });
        if (clientInitialized) {
            register.run();
        } else {
            PENDING_RECEIVERS.add(register);
        }
    }

    static void sendToServer(MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        if (ClientPlayNetworking.canSend(id)) {
            ClientPlayNetworking.send(id, FabricNetwork.encodePacket(packet));
        }
    }
}
