package org.haruyq.mediasystems.platform.forge;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPacket;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.haruyq.mediasystems.platform.PacketType;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
import org.jetbrains.annotations.Nullable;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Forge 1.20.1 networking backend using a single {@link SimpleChannel} carrying {@link RawEnvelope} messages
 * keyed by {@link PacketType#id()}, avoiding per-packet discriminator drift across all 100+ packets.
 */
public final class ForgeNetwork implements MsNetwork.Backend {
    private static final ResourceLocation CHANNEL_ID = MediaSystems.id("main");
    private final Map<ResourceLocation, Entry<?>> entries = new ConcurrentHashMap<>();
    private volatile SimpleChannel channel;
    private boolean attachmentsRegistered;

    private record Entry<P extends MsPacket>(
            PacketCodec<? super FriendlyByteBuf, P> codec,
            @Nullable BiConsumer<P, MsNetwork.ClientContext> clientHandler,
            @Nullable BiConsumer<P, MsNetwork.ServerContext> serverHandler,
            boolean networkThread) {

        @SuppressWarnings("unchecked")
        byte[] encode(MsPacket packet) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                codec.encode(buf, (P) packet);
                byte[] out = new byte[buf.readableBytes()];
                buf.readBytes(out);
                return out;
            } finally {
                buf.release();
            }
        }

        void dispatch(byte[] data, NetworkEvent.Context ctx) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
            final P decoded;
            try {
                decoded = codec.decode(buf);
            } finally {
                buf.release();
            }
            boolean toServer = ctx.getDirection() == NetworkDirection.PLAY_TO_SERVER;
            if (toServer) {
                if (serverHandler == null) {
                    return;
                }
                Runnable work = () -> serverHandler.accept(decoded, new MsNetwork.ServerContext() {
                    @Override public ServerPlayer player() { return ctx.getSender(); }
                    @Override public void enqueueWork(Runnable task) { ctx.enqueueWork(task); }
                });
                if (networkThread) {
                    work.run();
                } else {
                    ctx.enqueueWork(work);
                }
            } else {
                if (clientHandler == null) {
                    return;
                }
                Runnable work = () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        clientHandler.accept(decoded, new MsNetwork.ClientContext() {
                            @Override @Nullable public Player player() { return ClientPlayerHelper.player(); }
                            @Override public void enqueueWork(Runnable task) { ctx.enqueueWork(task); }
                        }));
                if (networkThread) {
                    work.run();
                } else {
                    ctx.enqueueWork(work);
                }
            }
        }
    }

    private static final class ClientPlayerHelper {
        @Nullable
        static Player player() {
            return net.minecraft.client.Minecraft.getInstance().player;
        }
    }

    private record RawEnvelope(ResourceLocation id, byte[] data) {
        static void encode(RawEnvelope msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.id);
            buf.writeByteArray(msg.data);
        }

        static RawEnvelope decode(FriendlyByteBuf buf) {
            ResourceLocation id = buf.readResourceLocation();
            byte[] data = buf.readByteArray(Integer.MAX_VALUE);
            return new RawEnvelope(id, data);
        }
    }

    private synchronized SimpleChannel ensureChannel(String protocolVersion) {
        if (channel == null) {
            String ver = protocolVersion == null || protocolVersion.isEmpty() ? "1" : protocolVersion;
            channel = NetworkRegistry.newSimpleChannel(CHANNEL_ID, () -> ver, ver::equals, ver::equals);
            channel.registerMessage(0, RawEnvelope.class, RawEnvelope::encode, RawEnvelope::decode, this::handle);
        }
        return channel;
    }

    private void handle(RawEnvelope msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        Entry<?> entry = entries.get(msg.id);
        if (entry != null) {
            entry.dispatch(msg.data, ctx);
        }
        ctx.setPacketHandled(true);
    }

    @Override
    public void registerPayloads(String protocolVersion, Consumer<MsNetwork.Registrar> callback) {
        ensureChannel(protocolVersion);
        RegistrarImpl registrar = new RegistrarImpl();
        if (!attachmentsRegistered) {
            attachmentsRegistered = true;
            Legacy120Attachments.registerPayloads(registrar);
        }
        callback.accept(registrar);
    }

    private final class RegistrarImpl implements MsNetwork.Registrar {
        @Override
        public <P extends MsPacket> void playToServer(PacketType<P> type,
                                                      PacketCodec<? super FriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ServerContext> handler) {
            entries.put(type.id(), new Entry<>(codec, null, handler, false));
        }

        @Override
        public <P extends MsPacket> void playToClient(PacketType<P> type,
                                                      PacketCodec<? super FriendlyByteBuf, P> codec,
                                                      BiConsumer<P, MsNetwork.ClientContext> handler) {
            entries.put(type.id(), new Entry<>(codec, handler, null, false));
        }

        @Override
        public <P extends MsPacket> void playBidirectional(PacketType<P> type,
                                                           PacketCodec<? super FriendlyByteBuf, P> codec,
                                                           BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                                                           BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            entries.put(type.id(), new Entry<>(codec, clientHandler, serverHandler, false));
        }

        @Override
        public <P extends MsPacket> void playBidirectionalOnNetworkThread(
                PacketType<P> type,
                PacketCodec<? super FriendlyByteBuf, P> codec,
                BiConsumer<P, MsNetwork.ClientContext> clientHandler,
                BiConsumer<P, MsNetwork.ServerContext> serverHandler) {
            entries.put(type.id(), new Entry<>(codec, clientHandler, serverHandler, true));
        }
    }

    private RawEnvelope pack(MsPacket packet) {
        ResourceLocation id = packet.packetType().id();
        Entry<?> entry = entries.get(id);
        if (entry == null) {
            throw new IllegalStateException("Unregistered packet type: " + id);
        }
        return new RawEnvelope(id, entry.encode(packet));
    }

    @Override
    public void sendToServer(MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch != null) {
            ch.sendToServer(pack(packet));
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch != null) {
            ch.send(PacketDistributor.PLAYER.with(() -> player), pack(packet));
        }
    }

    @Override
    public void sendToAllPlayers(MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch != null) {
            ch.send(PacketDistributor.ALL.noArg(), pack(packet));
        }
    }

    @Override
    public void sendToPlayersTrackingEntity(Entity entity, MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch != null) {
            ch.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), pack(packet));
        }
    }

    @Override
    public void sendToPlayersTrackingEntityAndSelf(Entity entity, MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch != null) {
            ch.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), pack(packet));
        }
    }

    @Override
    public void sendToChunk(ServerLevel level, ChunkPos pos, MsPacket packet) {
        SimpleChannel ch = channel;
        if (ch == null) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk != null) {
            ch.send(PacketDistributor.TRACKING_CHUNK.with(() -> chunk), pack(packet));
        }
    }
}
