package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.PacketType;
import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.entity.player.Player;

/** Client-only Fabric 1.21.1 networking helpers (isolated so dedicated servers never load client classes). */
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
            PacketType<P> type, BiConsumer<P, MsNetwork.ClientContext> handler) {
        Runnable register = () -> ClientPlayNetworking.registerGlobalReceiver(type.vanillaType(), (payload, ctx) ->
                handler.accept(payload, new MsNetwork.ClientContext() {
                    @Override @Nullable public Player player() { return ctx.player(); }
                    @Override public void enqueueWork(Runnable task) { ctx.client().execute(task); }
                }));
        if (clientInitialized) {
            register.run();
        } else {
            PENDING_RECEIVERS.add(register);
        }
    }

    static void sendToServer(MsPacket packet) {
        if (ClientPlayNetworking.canSend(packet.type())) {
            ClientPlayNetworking.send(packet);
        }
    }
}
