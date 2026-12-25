package org.haruyq.mediasystems.platform.fabric;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.MsPlatform;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketType;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;

import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/** Fabric 1.20.1 implementation of {@link MsNetwork.Backend}. */
public final class FabricNetwork implements MsNetwork.Backend {
    private static final boolean IS_CLIENT = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
    private static final Map<ResourceLocation, PacketCodec<? super FriendlyByteBuf, ?>> CODECS = new ConcurrentHashMap<>();
    private boolean attachmentsRegistered;

    @SuppressWarnings("unchecked")
    static FriendlyByteBuf encodePacket(MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        PacketCodec<? super FriendlyByteBuf, MsPacket> codec =
                (PacketCodec<? super FriendlyByteBuf, MsPacket>) CODECS.get(id);
        if (codec == null) {
            throw new IllegalStateException("Unregistered packet type: " + id);
        }
        FriendlyByteBuf buf = PacketByteBufs.create();
        codec.encode(buf, packet);
        return buf;
    }

    @Override
    public void registerPayloads(String protocolVersion, Consumer<MsNetwork.Registrar> callback) {
        RegistrarImpl registrar = new RegistrarImpl();
        if (!attachmentsRegistered) {
            attachmentsRegistered = true;
            Legacy120Attachments.registerPayloads(registrar);
        }
        callback.accept(registrar);
    }

    private static final class RegistrarImpl implements MsNetwork.Registrar {
        @Override
        public <P extends MsPacket> void playToServer(PacketType<P> type,
                                                      PacketCodec<? super FriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ServerContext> handler) {
            CODECS.put(type.id(), codec);
            ServerPlayNetworking.registerGlobalReceiver(type.id(), (server, player, netHandler, buf, responseSender) -> {
                P decoded = codec.decode(buf);
                server.execute(() -> handler.accept(decoded, new MsNetwork.ServerContext() {
                    @Override public ServerPlayer player() { return player; }
                    @Override public void enqueueWork(Runnable task) { server.execute(task); }
                }));
            });
        }

        @Override
        public <P extends MsPacket> void playToClient(PacketType<P> type,
                                                      PacketCodec<? super FriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ClientContext> handler) {
            CODECS.put(type.id(), codec);
            if (IS_CLIENT) {
                FabricClientNetwork.registerReceiver(type, codec, handler, false);
            }
        }

        @Override
        public <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                           PacketCodec<? super FriendlyByteBuf, P> codec,
                                                           BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                                                           BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            playToServer(type, codec, serverHandler);
            if (IS_CLIENT) {
                FabricClientNetwork.registerReceiver(type, codec, clientHandler, false);
            }
        }

        @Override
        public <P extends MsPacket> void playBidirectionalOnNetworkThread(
                PacketType<P> type,
                PacketCodec<? super FriendlyByteBuf, P> codec,
                BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            CODECS.put(type.id(), codec);
            ServerPlayNetworking.registerGlobalReceiver(type.id(), (server, player, netHandler, buf, responseSender) -> {
                P decoded = codec.decode(buf);
                serverHandler.accept(decoded, new MsNetwork.ServerContext() {
                    @Override public ServerPlayer player() { return player; }
                    @Override public void enqueueWork(Runnable task) { server.execute(task); }
                });
            });
            if (IS_CLIENT) {
                FabricClientNetwork.registerReceiver(type, codec, clientHandler, true);
            }
        }
    }

    @Override
    public void sendToServer(MsPacket packet) {
        if (IS_CLIENT) {
            FabricClientNetwork.sendToServer(packet);
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, MsPacket packet) {
        ServerPlayNetworking.send(player, packet.packetType().id(), encodePacket(packet));
    }

    @Override
    public void sendToAllPlayers(MsPacket packet) {
        MinecraftServer server = MsPlatform.currentServer();
        if (server == null) {
            return;
        }
        ResourceLocation id = packet.packetType().id();
        for (ServerPlayer player : PlayerLookup.all(server)) {
            ServerPlayNetworking.send(player, id, encodePacket(packet));
        }
    }

    @Override
    public void sendToPlayersTrackingEntity(Entity entity, MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            ServerPlayNetworking.send(player, id, encodePacket(packet));
        }
    }

    @Override
    public void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        if (entity instanceof ServerPlayer self) {
            ServerPlayNetworking.send(self, id, encodePacket(packet));
        }
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            if (player != entity) {
                ServerPlayNetworking.send(player, id, encodePacket(packet));
            }
        }
    }

    @Override
    public void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        for (ServerPlayer player : PlayerLookup.tracking(level, pos)) {
            ServerPlayNetworking.send(player, id, encodePacket(packet));
        }
    }
}
