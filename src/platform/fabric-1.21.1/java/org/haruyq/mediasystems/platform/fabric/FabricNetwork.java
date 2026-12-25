package org.haruyq.mediasystems.platform.fabric;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.MsPlatform;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketType;

import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/** Fabric 1.21.1 implementation of {@link MsNetwork.Backend}. */
public final class FabricNetwork implements MsNetwork.Backend {
    private static final boolean IS_CLIENT = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;

    private static <P> StreamCodec<RegistryFriendlyByteBuf, P> toVanilla(
            PacketCodec<? super RegistryFriendlyByteBuf, P> codec) {
        return StreamCodec.of(codec::encode, codec::decode);
    }

    private static MsNetwork.ServerContext serverCtx(ServerPlayNetworking.Context ctx) {
        return new MsNetwork.ServerContext() {
            @Override public ServerPlayer player() { return ctx.player(); }
            @Override public void enqueueWork(Runnable task) { ctx.server().execute(task); }
        };
    }

    @Override
    public void registerPayloads(String protocolVersion, Consumer<MsNetwork.Registrar> callback) {
        callback.accept(new RegistrarImpl());
    }

    private static final class RegistrarImpl implements MsNetwork.Registrar {
        @Override
        public <P extends MsPacket> void playToServer(PacketType<P> type,
                                                      PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ServerContext> handler) {
            PayloadTypeRegistry.playC2S().register(type.vanillaType(), toVanilla(codec));
            ServerPlayNetworking.registerGlobalReceiver(type.vanillaType(),
                    (payload, ctx) -> handler.accept(payload, serverCtx(ctx)));
        }

        @Override
        public <P extends MsPacket> void playToClient(PacketType<P> type,
                                                      PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ClientContext> handler) {
            PayloadTypeRegistry.playS2C().register(type.vanillaType(), toVanilla(codec));
            if (IS_CLIENT) {
                FabricClientNetwork.registerReceiver(type, handler);
            }
        }

        @Override
        public <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                           PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                           BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                                                           BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            StreamCodec<RegistryFriendlyByteBuf, P> vanilla = toVanilla(codec);
            PayloadTypeRegistry.playS2C().register(type.vanillaType(), vanilla);
            PayloadTypeRegistry.playC2S().register(type.vanillaType(), vanilla);
            ServerPlayNetworking.registerGlobalReceiver(type.vanillaType(),
                    (payload, ctx) -> serverHandler.accept(payload, serverCtx(ctx)));
            if (IS_CLIENT) {
                FabricClientNetwork.registerReceiver(type, clientHandler);
            }
        }

        @Override
        public <P extends MsPacket> void playBidirectionalOnNetworkThread(
                PacketType<P> type,
                PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            playBidirectional(type, codec, clientHandler, serverHandler);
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
        ServerPlayNetworking.send(player, packet);
    }

    @Override
    public void sendToAllPlayers(MsPacket packet) {
        MinecraftServer server = MsPlatform.currentServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer player : PlayerLookup.all(server)) {
            ServerPlayNetworking.send(player, packet);
        }
    }

    @Override
    public void sendToPlayersTrackingEntity(Entity entity, MsPacket packet) {
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            ServerPlayNetworking.send(player, packet);
        }
    }

    @Override
    public void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet) {
        if (entity instanceof ServerPlayer self) {
            ServerPlayNetworking.send(self, packet);
        }
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            if (player != entity) {
                ServerPlayNetworking.send(player, packet);
            }
        }
    }

    @Override
    public void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet) {
        for (ServerPlayer player : PlayerLookup.tracking(level, pos)) {
            ServerPlayNetworking.send(player, packet);
        }
    }
}
