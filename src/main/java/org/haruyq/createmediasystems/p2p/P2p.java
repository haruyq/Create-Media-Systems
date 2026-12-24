package org.haruyq.createmediasystems.p2p;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.haruyq.createmediasystems.CreateMediaSystems;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.codec.NeoForgeStreamCodecs;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Direct P2P signaling over NeoForge's own network channel (always enabled, no external API). A player asks this
 * server to host or join a room; peers then exchange WebRTC offers, answers and direct ICE candidates through the
 * server and carry all media directly between themselves (see Transport).
 * <p>
 * A player hosts one room and may sit in any number of others at once: two players each sharing a disc watch each
 * other's.
 */
public final class P2p {
    /** Longest name of a host to join: a player's. */
    static final int MAX_HOST_NAME = 16;
    static final int MAX_ROOMS = 64;
    static final int MAX_VIEWERS = 16;
    private static final int MAX_REASON = 256;
    static final long COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(3);
    static final long RATE_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(10);
    static final int RATE_MESSAGES = 64;
    static final int RATE_BYTES = 128 * 1024;

    private static final Object LOCK = new Object();
    /** Under LOCK. Rooms by host, and each player's active seat per room. */
    private static final Map<UUID, Room> ROOMS = new HashMap<>();
    private static final Map<Seat, Member> MEMBERS = new HashMap<>();
    private static long nextSessionId;
    private static boolean stopping;
    /** Server thread only. */
    private static final Map<Seat, Long> LAST_REQUEST = new HashMap<>();
    /** Overridden in tests. */
    static Supplier<List<String>> stunUrls = P2pFeature::stunUrls;
    static LongSupplier clock = System::nanoTime;

    private static final class RateLimit {
        private long windowStart = clock.getAsLong();
        private int messages;
        private int bytes;
        /** Legitimate peers served in this window (capped at MAX_VIEWERS), so viewer churn does not shrink quota mid-window. */
        private int windowPeers;
        private final Map<UUID, int[]> edges = new HashMap<>();

        void notePeer(int readyCount) {
            resetIfExpired(clock.getAsLong(), readyCount);
            windowPeers = Math.min(MAX_VIEWERS, Math.max(windowPeers + 1, readyCount));
        }

        private void resetIfExpired(long now, int scale) {
            if (now - windowStart > RATE_WINDOW_NANOS) {
                windowStart = now;
                messages = 0;
                bytes = 0;
                edges.clear();
                windowPeers = Math.min(MAX_VIEWERS, Math.max(0, scale));
            }
        }

        boolean allow(UUID target, int size, int scale) {
            long now = clock.getAsLong();
            resetIfExpired(now, scale);
            messages++;
            bytes += size;
            int multiplier = Math.max(1, Math.min(MAX_VIEWERS, Math.max(scale, windowPeers)));
            if (messages > RATE_MESSAGES * multiplier || bytes > RATE_BYTES * multiplier) {
                return false;
            }
            int[] edge = edges.computeIfAbsent(target, k -> new int[2]);
            edge[0]++;
            edge[1] += size;
            return edge[0] <= RATE_MESSAGES && edge[1] <= RATE_BYTES;
        }
    }

    private static final class Viewer {
        final Player player;
        final int request;
        boolean ready;
        final RateLimit rate = new RateLimit();

        Viewer(Player player, int request) {
            this.player = player;
            this.request = request;
        }
    }

    private static final class Room {
        final long id;
        final Player host;
        boolean hostReady;
        final RateLimit hostRate = new RateLimit();
        final Map<UUID, Viewer> viewers = new LinkedHashMap<>();

        Room(long id, Player host) {
            this.id = id;
            this.host = host;
        }

        List<UUID> readyViewers() {
            return viewers.values().stream().filter(v -> v.ready).map(v -> v.player.id()).toList();
        }
    }

    /** {@code player}'s place in {@code host}'s room: their own, which they host, or another's. */
    private record Seat(UUID player, UUID host) {
        boolean hosts() {
            return player.equals(host);
        }
    }

    private record Member(int request, Room room) {
    }

    /** Who asked: whether they have left the server since, and how to send them something. */
    record Player(UUID id, BooleanSupplier gone, Consumer<CustomPacketPayload> send) {
    }

    private P2p() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            UUID id = event.getEntity().getUUID();
            logout(id);
            LAST_REQUEST.keySet().removeIf(seat -> seat.player().equals(id) || seat.host().equals(id));
        });
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> start());
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> stop());
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC,
                (payload, context) -> request((ServerPlayer) context.player(), payload));
        registrar.playToServer(Ready.TYPE, Ready.CODEC,
                (payload, context) -> ready(context.player().getUUID(), payload));
        registrar.playToServer(ClientSignal.TYPE, ClientSignal.CODEC,
                (payload, context) -> signal(context.player().getUUID(), payload));
        registrar.playToClient(Session.TYPE, Session.CODEC,
                (payload, context) -> P2pClient.session(payload));
        registrar.playToClient(Peers.TYPE, Peers.CODEC,
                (payload, context) -> P2pClient.peers(payload));
        registrar.playToClient(ServerSignal.TYPE, ServerSignal.CODEC,
                (payload, context) -> P2pClient.signal(payload));
        registrar.playToClient(Closed.TYPE, Closed.CODEC,
                (payload, context) -> P2pClient.closed(payload));
        registrar.playToClient(Notice.TYPE, Notice.CODEC,
                (payload, context) -> P2pClient.notice(payload.message(), payload.request()));
    }

    static void request(ServerPlayer player, Request request) {
        UUID id = player.getUUID();
        if (request.action() == Action.LEAVE) {
            leave(id, request.id());
            return;
        }
        ServerPlayer host = request.action() == Action.JOIN
                ? player.server.getPlayerList().getPlayerByName(request.host()) : null;
        if (request.action() == Action.JOIN && host == null) {
            notice(player, request, Component.translatable("create_media_systems.p2p.no_room", request.host()));
            return;
        }
        // Each seat by itself: a player near two discs asks for both rooms at once.
        Seat seat = new Seat(id, host == null ? id : host.getUUID());
        long now = clock.getAsLong();
        Long last = LAST_REQUEST.get(seat);
        if (last != null && now - last < COOLDOWN_NANOS) {
            notice(player, request, Component.translatable("create_media_systems.p2p.cooldown"));
            return;
        }
        LAST_REQUEST.put(seat, now);
        Player actor = new Player(id, player::hasDisconnected, payload -> {
            if (!player.hasDisconnected()) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        });
        request(actor, request, host == null ? null : host.getUUID());
    }

    /**
     * Opens a hosted room or joins {@code host}'s room for {@code player}, replacing any previous seat they had in
     * that same room while leaving their seats in other rooms intact.
     */
    static void request(Player player, Request request, UUID host) {
        synchronized (LOCK) {
            if (stopping) {
                deliver(player, new Notice(Component.translatable("create_media_systems.p2p.no_room", request.host()),
                        request.id()));
                return;
            }
            if (host == null) {
                Seat seat = new Seat(player.id(), player.id());
                end(seat, "The host started a new session");
                if (ROOMS.size() >= MAX_ROOMS) {
                    deliver(player, new Notice(Component.translatable("create_media_systems.p2p.too_many_rooms"),
                            request.id()));
                    return;
                }
                Room room = new Room(++nextSessionId, player);
                ROOMS.put(player.id(), room);
                MEMBERS.put(seat, new Member(request.id(), room));
                deliver(player, new Session(new Protocol.Session(room.id, player.id(), player.id(), true,
                        sanitizedStunUrls()), request.id()));
                return;
            }
            Room room = ROOMS.get(host);
            if (room == null || host.equals(player.id())) {
                deliver(player, new Notice(Component.translatable("create_media_systems.p2p.no_room", request.host()),
                        request.id()));
                return;
            }
            Seat seat = new Seat(player.id(), host);
            end(seat, null);
            if (room.viewers.size() >= MAX_VIEWERS) {
                deliver(player, new Notice(Component.translatable("create_media_systems.p2p.full"), request.id()));
                return;
            }
            room.viewers.put(player.id(), new Viewer(player, request.id()));
            MEMBERS.put(seat, new Member(request.id(), room));
            deliver(player, new Session(new Protocol.Session(room.id, player.id(), host, false,
                    sanitizedStunUrls()), request.id()));
        }
    }

    /** Marks {@code playerId} ready to signal in their assigned session and broadcasts updated peers. */
    static void ready(UUID playerId, Ready ready) {
        synchronized (LOCK) {
            Room room = ROOMS.get(ready.hostId());
            if (stopping || room == null || room.id != ready.sessionId()) {
                return;
            }
            if (playerId.equals(room.host.id())) {
                if (!room.hostReady) {
                    room.hostReady = true;
                    broadcastPeers(room);
                }
                return;
            }
            Viewer viewer = room.viewers.get(playerId);
            if (viewer != null && !viewer.ready) {
                viewer.ready = true;
                room.hostRate.notePeer(room.readyViewers().size());
                broadcastPeers(room);
            }
        }
    }

    /** Validates and forwards one WebRTC signaling message between host and viewer. */
    static void signal(UUID senderId, ClientSignal signal) {
        synchronized (LOCK) {
            Room room = ROOMS.get(signal.hostId());
            if (stopping || room == null || room.id != signal.sessionId()) {
                return;
            }
            boolean isHost = senderId.equals(room.host.id()) && room.hostReady;
            Viewer senderViewer = isHost ? null : room.viewers.get(senderId);
            if (!isHost && (senderViewer == null || !senderViewer.ready)) {
                return;
            }
            int cost = signal.data().length() + signal.sdpMid().length() + 64;
            if (isHost) {
                if (!room.hostRate.allow(signal.to(), cost, room.readyViewers().size())) {
                    close(room, "Too many signaling messages");
                    return;
                }
                if (signal.kind() == SignalKind.ANSWER || !validPayload(signal)) {
                    return;
                }
                Viewer target = room.viewers.get(signal.to());
                if (target != null && target.ready) {
                    deliver(target.player, new ServerSignal(room.id, room.host.id(), senderId, signal.kind(),
                            signal.data(), signal.sdpMid(), signal.sdpMlineIndex()));
                }
            } else {
                if (!senderViewer.rate.allow(signal.to(), cost, 1)) {
                    removeViewer(room, senderId, "Too many signaling messages");
                    return;
                }
                if (signal.kind() == SignalKind.OFFER || !signal.to().equals(room.host.id())
                        || !room.hostReady || !validPayload(signal)) {
                    return;
                }
                deliver(room.host, new ServerSignal(room.id, room.host.id(), senderId, signal.kind(),
                        signal.data(), signal.sdpMid(), signal.sdpMlineIndex()));
            }
        }
    }

    private static boolean validPayload(ClientSignal signal) {
        return switch (signal.kind()) {
            case OFFER, ANSWER -> Protocol.isValidSdp(signal.data());
            case ICE -> Protocol.isDirectCandidate(signal.data())
                    && Protocol.isValidSdpMid(signal.sdpMid())
                    && Protocol.isValidMlineIndex(signal.sdpMlineIndex());
        };
    }

    /** Ends {@code player}'s request {@code request}, unless a later one for its seat replaced it. */
    static void leave(UUID player, int request) {
        synchronized (LOCK) {
            for (Seat seat : List.copyOf(MEMBERS.keySet())) {
                Member member = MEMBERS.get(seat);
                if (seat.player().equals(player) && member != null && member.request == request) {
                    end(seat, "The host left");
                }
            }
        }
    }

    static void logout(UUID player) {
        synchronized (LOCK) {
            for (Seat seat : List.copyOf(MEMBERS.keySet())) {
                if (seat.player().equals(player)) {
                    end(seat, "The host left");
                }
            }
        }
    }

    /** Under LOCK. Takes a player out of {@code seat}'s room; a host's room closes for every viewer. */
    private static void end(Seat seat, String hostCloseReason) {
        Member member = MEMBERS.remove(seat);
        if (member == null || member.room == null) {
            return;
        }
        Room room = member.room;
        if (seat.hosts()) {
            close(room, hostCloseReason != null ? hostCloseReason : "The host left");
        } else {
            removeViewer(room, seat.player(), null);
        }
    }

    /** Under LOCK. */
    private static void close(Room room, String reason) {
        if (!ROOMS.remove(room.host.id(), room)) {
            return;
        }
        MEMBERS.values().removeIf(member -> member.room == room);
        deliver(room.host, new Closed(room.id, room.host.id(), reason));
        for (Viewer viewer : room.viewers.values()) {
            deliver(viewer.player, new Closed(room.id, room.host.id(), reason));
        }
        room.viewers.clear();
    }

    /** Under LOCK. */
    private static void removeViewer(Room room, UUID viewerId, String reason) {
        Viewer removed = room.viewers.remove(viewerId);
        MEMBERS.remove(new Seat(viewerId, room.host.id()));
        if (removed != null) {
            if (reason != null) {
                deliver(removed.player, new Closed(room.id, room.host.id(), reason));
            }
            if (removed.ready) {
                broadcastPeers(room);
            }
        }
    }

    /** Under LOCK. Host sees every ready viewer; each ready viewer only learns that the room is live. */
    private static void broadcastPeers(Room room) {
        List<UUID> readyViewers = room.readyViewers();
        if (room.hostReady) {
            deliver(room.host, new Peers(room.id, room.host.id(), readyViewers));
        }
        for (Viewer viewer : room.viewers.values()) {
            if (viewer.ready) {
                deliver(viewer.player, new Peers(room.id, room.host.id(), List.of()));
            }
        }
    }

    private static List<String> sanitizedStunUrls() {
        List<String> urls = stunUrls.get();
        if (urls == null) {
            return List.of(Protocol.DEFAULT_STUN_URL);
        }
        return urls.stream()
                .map(Protocol::normalizeStunUrl)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .limit(Protocol.MAX_STUN_URLS)
                .toList();
    }

    private static void deliver(Player player, CustomPacketPayload payload) {
        if (!player.gone().getAsBoolean()) {
            player.send().accept(payload);
        }
    }

    static void start() {
        synchronized (LOCK) {
            stopping = false;
        }
    }

    static void stop() {
        synchronized (LOCK) {
            stopping = true;
            for (Room room : List.copyOf(ROOMS.values())) {
                close(room, "The server is stopping");
            }
            ROOMS.clear();
            MEMBERS.clear();
        }
        LAST_REQUEST.clear();
    }

    private static void notice(ServerPlayer player, Request request, Component message) {
        PacketDistributor.sendToPlayer(player, new Notice(message, request.id()));
    }

    public enum Action {
        HOST, JOIN, LEAVE
    }

    public enum SignalKind {
        OFFER, ANSWER, ICE;

        static final StreamCodec<ByteBuf, SignalKind> CODEC = ByteBufCodecs.idMapper(
                i -> values()[Math.floorMod(i, values().length)], Enum::ordinal);
    }

    /**
     * Client → server: request {@code id} (numbered by the client) to host a room or join {@code host}'s; or to leave
     * what request {@code id} got.
     */
    public record Request(Action action, int id, String host) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(CreateMediaSystems.id("p2p_request"));
        static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Action.values()[Math.floorMod(i, Action.values().length)], Action::ordinal), Request::action,
                ByteBufCodecs.VAR_INT, Request::id,
                ByteBufCodecs.stringUtf8(MAX_HOST_NAME), Request::host,
                Request::new);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /** Client → server: this client's WebRTC Transport is ready to receive peers and signals for {@code sessionId}. */
    public record Ready(long sessionId, UUID hostId) implements CustomPacketPayload {
        public static final Type<Ready> TYPE = new Type<>(CreateMediaSystems.id("p2p_ready"));
        static final StreamCodec<ByteBuf, Ready> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Ready::sessionId,
                UUIDUtil.STREAM_CODEC, Ready::hostId,
                Ready::new);

        @Override
        public Type<Ready> type() {
            return TYPE;
        }
    }

    /** Client → server: one WebRTC signaling message (offer, answer or direct ICE candidate) addressed to {@code to}. */
    public record ClientSignal(long sessionId, UUID hostId, UUID to, SignalKind kind, String data,
                               String sdpMid, int sdpMlineIndex) implements CustomPacketPayload {
        public static final Type<ClientSignal> TYPE = new Type<>(CreateMediaSystems.id("p2p_signal_c2s"));
        static final StreamCodec<ByteBuf, ClientSignal> CODEC = NeoForgeStreamCodecs.composite(
                ByteBufCodecs.VAR_LONG, ClientSignal::sessionId,
                UUIDUtil.STREAM_CODEC, ClientSignal::hostId,
                UUIDUtil.STREAM_CODEC, ClientSignal::to,
                SignalKind.CODEC, ClientSignal::kind,
                ByteBufCodecs.stringUtf8(Protocol.MAX_SDP), ClientSignal::data,
                ByteBufCodecs.stringUtf8(Protocol.MAX_SDP_MID), ClientSignal::sdpMid,
                ByteBufCodecs.VAR_INT, ClientSignal::sdpMlineIndex,
                ClientSignal::new);

        @Override
        public Type<ClientSignal> type() {
            return TYPE;
        }
    }

    /** Server → client: session assignment for request {@code request}, carrying the server's STUN list. */
    public record Session(Protocol.Session session, int request) implements CustomPacketPayload {
        public static final Type<Session> TYPE = new Type<>(CreateMediaSystems.id("p2p_session"));
        static final StreamCodec<ByteBuf, Session> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, s -> s.session().sessionId(),
                UUIDUtil.STREAM_CODEC, s -> s.session().peerId(),
                UUIDUtil.STREAM_CODEC, s -> s.session().hostId(),
                ByteBufCodecs.BOOL, s -> s.session().host(),
                ByteBufCodecs.stringUtf8(Protocol.MAX_STUN_URL).apply(ByteBufCodecs.list(Protocol.MAX_STUN_URLS)),
                s -> s.session().stunUrls(),
                ByteBufCodecs.VAR_INT, Session::request,
                (sessionId, peerId, hostId, host, stunUrls, request) ->
                        new Session(new Protocol.Session(sessionId, peerId, hostId, host, stunUrls), request));

        @Override
        public Type<Session> type() {
            return TYPE;
        }
    }

    /** Server → client: current ready viewers in {@code hostId}'s room (empty for viewers, who only signal the host). */
    public record Peers(long sessionId, UUID hostId, List<UUID> viewers) implements CustomPacketPayload {
        public static final Type<Peers> TYPE = new Type<>(CreateMediaSystems.id("p2p_peers"));
        static final StreamCodec<ByteBuf, Peers> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Peers::sessionId,
                UUIDUtil.STREAM_CODEC, Peers::hostId,
                UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_VIEWERS)), Peers::viewers,
                Peers::new);

        @Override
        public Type<Peers> type() {
            return TYPE;
        }
    }

    /** Server → client: forwarded WebRTC signaling message from {@code from}. */
    public record ServerSignal(long sessionId, UUID hostId, UUID from, SignalKind kind, String data,
                               String sdpMid, int sdpMlineIndex) implements CustomPacketPayload {
        public static final Type<ServerSignal> TYPE = new Type<>(CreateMediaSystems.id("p2p_signal_s2c"));
        static final StreamCodec<ByteBuf, ServerSignal> CODEC = NeoForgeStreamCodecs.composite(
                ByteBufCodecs.VAR_LONG, ServerSignal::sessionId,
                UUIDUtil.STREAM_CODEC, ServerSignal::hostId,
                UUIDUtil.STREAM_CODEC, ServerSignal::from,
                SignalKind.CODEC, ServerSignal::kind,
                ByteBufCodecs.stringUtf8(Protocol.MAX_SDP), ServerSignal::data,
                ByteBufCodecs.stringUtf8(Protocol.MAX_SDP_MID), ServerSignal::sdpMid,
                ByteBufCodecs.VAR_INT, ServerSignal::sdpMlineIndex,
                ServerSignal::new);

        @Override
        public Type<ServerSignal> type() {
            return TYPE;
        }
    }

    /** Server → client: {@code sessionId} in {@code hostId}'s room has closed. */
    public record Closed(long sessionId, UUID hostId, String reason) implements CustomPacketPayload {
        public static final Type<Closed> TYPE = new Type<>(CreateMediaSystems.id("p2p_closed"));
        static final StreamCodec<ByteBuf, Closed> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Closed::sessionId,
                UUIDUtil.STREAM_CODEC, Closed::hostId,
                ByteBufCodecs.stringUtf8(MAX_REASON), Closed::reason,
                Closed::new);

        @Override
        public Type<Closed> type() {
            return TYPE;
        }
    }

    /** Server → client: why their request {@code request} failed. */
    public record Notice(Component message, int request) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(CreateMediaSystems.id("p2p_notice"));
        static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = StreamCodec.composite(
                ComponentSerialization.TRUSTED_STREAM_CODEC, Notice::message,
                ByteBufCodecs.VAR_INT, Notice::request,
                Notice::new);

        @Override
        public Type<Notice> type() {
            return TYPE;
        }
    }
}
