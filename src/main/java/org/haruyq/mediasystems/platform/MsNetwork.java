package org.haruyq.mediasystems.platform;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

//? if >=1.21 {
import net.minecraft.network.RegistryFriendlyByteBuf;
//?} else {
/*import net.minecraft.network.FriendlyByteBuf;*/
//?}
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;

/**
 * Loader- and version-neutral networking facade replacing NeoForge {@code PayloadRegistrar} and
 * {@code PacketDistributor}.
 */
public final class MsNetwork {
    public interface ServerContext {
        ServerPlayer player();

        void enqueueWork(Runnable task);
    }

    public interface ClientContext {
        @Nullable
        Player player();

        void enqueueWork(Runnable task);
    }

    public interface Registrar {
        default Registrar versioned(String version) {
            return this;
        }

        //? if >=1.21 {
        <P extends MsPacket> void playToServer(PacketType<P> type,
                                               PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                               BiConsumer<P, ServerContext> handler);

        <P extends MsPacket> void playToClient(PacketType<P> type,
                                               PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                               BiConsumer<P, ClientContext> handler);

        <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                    PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                    BiConsumer<P, ClientContext> clientHandler,
                                                    BiConsumer<P, ServerContext> serverHandler);

        /** Registers a bidirectional packet handled directly on the Netty I/O thread for minimal latency. */
        <P extends MsPacket> void playBidirectionalOnNetworkThread(PacketType<P> type,
                                                                   PacketCodec<? super RegistryFriendlyByteBuf, P> codec,
                                                                   BiConsumer<P, ClientContext> clientHandler,
                                                                   BiConsumer<P, ServerContext> serverHandler);
        //?} else {
        /*<P extends MsPacket> void playToServer(PacketType<P> type,
                                               PacketCodec<? super FriendlyByteBuf, P> codec,
                                               BiConsumer<P, ServerContext> handler);

        <P extends MsPacket> void playToClient(PacketType<P> type,
                                               PacketCodec<? super FriendlyByteBuf, P> codec,
                                               BiConsumer<P, ClientContext> handler);

        <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                    PacketCodec<? super FriendlyByteBuf, P> codec,
                                                    BiConsumer<P, ClientContext> clientHandler,
                                                    BiConsumer<P, ServerContext> serverHandler);

        <P extends MsPacket> void playBidirectionalOnNetworkThread(PacketType<P> type,
                                                                   PacketCodec<? super FriendlyByteBuf, P> codec,
                                                                   BiConsumer<P, ClientContext> clientHandler,
                                                                   BiConsumer<P, ServerContext> serverHandler);*/
        //?}
    }

    public interface Backend {
        void registerPayloads(String protocolVersion, Consumer<Registrar> callback);

        void sendToServer(MsPacket packet);

        void sendToPlayer(ServerPlayer player, MsPacket packet);

        void sendToAllPlayers(MsPacket packet);

        void sendToPlayersTrackingEntity(Entity entity, MsPacket packet);

        void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet);

        void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet);
    }

    private MsNetwork() {
    }

    private static Backend backend() {
        return MsPlatform.services().network();
    }

    public static void registerPayloads(String protocolVersion, Consumer<Registrar> callback) {
        backend().registerPayloads(protocolVersion, callback);
    }

    public static void sendToServer(MsPacket packet) {
        backend().sendToServer(packet);
    }

    public static void sendToPlayer(ServerPlayer player, MsPacket packet) {
        backend().sendToPlayer(player, packet);
    }

    public static void sendToAllPlayers(MsPacket packet) {
        backend().sendToAllPlayers(packet);
    }

    public static void sendToPlayersTrackingEntity(Entity entity, MsPacket packet) {
        backend().sendToPlayersTrackingEntity(entity, packet);
    }

    public static void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet) {
        backend().sendToPlayersTrackingEntityAndSelf(entity, packet);
    }

    public static void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet) {
        backend().sendToChunk(level, pos, packet);
    }
}
