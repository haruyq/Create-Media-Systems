package org.haruyq.mediasystems.platform.neoforge;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketType;
import org.jetbrains.annotations.Nullable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class NeoForgeNetwork implements MsNetwork.Backend {
    public static MsNetwork.Registrar wrap(PayloadRegistrar registrar) {
        return new RegistrarImpl(registrar);
    }

    private static <P> StreamCodec<RegistryFriendlyByteBuf, P> toVanilla(PacketCodec<? super RegistryFriendlyByteBuf, P> codec) {
        return StreamCodec.of(codec::encode, codec::decode);
    }

    private static MsNetwork.ServerContext serverCtx(IPayloadContext ctx) {
        return new MsNetwork.ServerContext() {
            @Override
            public ServerPlayer player() {
                return (ServerPlayer) ctx.player();
            }

            @Override
            public void enqueueWork(Runnable task) {
                ctx.enqueueWork(task);
            }
        };
    }

    private static MsNetwork.ClientContext clientCtx(IPayloadContext ctx) {
        return new MsNetwork.ClientContext() {
            @Override
            @Nullable
            public Player player() {
                return ctx.player();
            }

            @Override
            public void enqueueWork(Runnable task) {
                ctx.enqueueWork(task);
            }
        };
    }

    private static final class RegistrarImpl implements MsNetwork.Registrar {
        private final PayloadRegistrar registrar;

        RegistrarImpl(PayloadRegistrar registrar) {
            this.registrar = registrar;
        }

        @Override
        public MsNetwork.Registrar versioned(String version) {
            return new RegistrarImpl(registrar.versioned(version));
        }

        @Override
        public <P extends MsPacket> void playToServer(PacketType<P> type,
                                                      PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ServerContext> handler) {
            registrar.playToServer(type.vanillaType(), toVanilla(codec),
                    (payload, ctx) -> handler.accept(payload, serverCtx(ctx)));
        }

        @Override
        public <P extends MsPacket> void playToClient(PacketType<P> type,
                                                      PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ClientContext> handler) {
            registrar.playToClient(type.vanillaType(), toVanilla(codec),
                    (payload, ctx) -> handler.accept(payload, clientCtx(ctx)));
        }

        @Override
        public <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                           PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                           BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                                                           BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            registrar.playBidirectional(type.vanillaType(), toVanilla(codec), new DirectionalPayloadHandler<>(
                    (payload, ctx) -> clientHandler.accept(payload, clientCtx(ctx)),
                    (payload, ctx) -> serverHandler.accept(payload, serverCtx(ctx))));
        }

        @Override
        public <P extends MsPacket> void playBidirectionalOnNetworkThread(PacketType<P> type,
                                                                          PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                                          BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                                                                          BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            registrar.executesOn(HandlerThread.NETWORK).playBidirectional(type.vanillaType(), toVanilla(codec),
                    new DirectionalPayloadHandler<>(
                            (payload, ctx) -> clientHandler.accept(payload, clientCtx(ctx)),
                            (payload, ctx) -> serverHandler.accept(payload, serverCtx(ctx))));
        }
    }

    @Override
    public void registerPayloads(String protocolVersion, Consumer<MsNetwork.Registrar> callback) {
        NeoForgePlatformServices.modBus().addListener((RegisterPayloadHandlersEvent event) ->
                callback.accept(wrap(event.registrar(protocolVersion))));
    }

    @Override
    public void sendToServer(MsPacket packet) {
        PacketDistributor.sendToServer(packet);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, MsPacket packet) {
        PacketDistributor.sendToPlayer(player, packet);
    }

    @Override
    public void sendToAllPlayers(MsPacket packet) {
        PacketDistributor.sendToAllPlayers(packet);
    }

    @Override
    public void sendToPlayersTrackingEntity(Entity entity, MsPacket packet) {
        PacketDistributor.sendToPlayersTrackingEntity(entity, packet);
    }

    @Override
    public void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, packet);
    }

    @Override
    public void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet) {
        PacketDistributor.sendToPlayersTrackingChunk(level, pos, packet);
    }
}
