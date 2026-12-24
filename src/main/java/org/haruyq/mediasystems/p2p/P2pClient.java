package org.haruyq.mediasystems.p2p;

import org.haruyq.mediasystems.platform.MsThreads;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.ClientFiles;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * {@code /cms p2p}: this client's side of direct P2P (see P2p). Signaling runs over NeoForge packets through the
 * Minecraft server; media travels directly over WebRTC DataChannels and RTP tracks (see Transport). Game thread only,
 * except for Transport's callbacks which bounce back to it.
 * <p>
 * A client has a seat in each room it is in: its own, which it hosts, and every host's it joined, each with a session
 * of its own.
 */
public final class P2pClient {
    /** This client's seat in one host's room. */
    private static final class Seat {
        /** The request number that created this seat; older responses belong to a seat already left. */
        final int first;
        /** Unresolved host/join requests sent for this seat, so leaving cancels whichever the server accepted. */
        final Set<Integer> inflight = ConcurrentHashMap.newKeySet();
        /** The latest host or join request number for it; 0 once left. */
        volatile int wanted;
        /** The request whose session opened {@link #transport} (or is opening it); 0 if none. */
        volatile int session;
        /** Server-assigned monotonic session id for {@link #transport}; 0 if none. */
        volatile long sessionId;
        volatile Transport transport;

        Seat(int first) {
            this.first = first;
        }
    }

    /** By the room's host. Changed on the game thread; read from any. */
    private static final Map<UUID, Seat> SEATS = new ConcurrentHashMap<>();
    private static volatile Transport.Listener media;
    private static BiConsumer<UUID, Transport> changed = (host, session) -> {};
    /** Numbers are never reused, not even on another server. */
    private static int requests;
    /** The game thread, the server, and how a session's Transport opens; overridden in tests. */
    static Executor game = task -> Minecraft.getInstance().execute(task);
    static Consumer<CustomPacketPayload> server = payload -> {
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(payload);
        }
    };
    static Opener open = (session, listener, signal) -> {
        try {
            Transport.loadNatives(ClientFiles.DIR.resolve("webrtc"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Transport.open(session, listener, signal);
    };

    interface Opener {
        Transport open(Protocol.Session session, Transport.Listener listener, Consumer<Transport.Signal> signal);
    }

    private P2pClient() {
    }

    public static void register(IEventBus modBus) {
        P2pOverlay.register(modBus);
        NeoForge.EVENT_BUS.addListener(P2pClient::registerCommands);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> logout());
        // Fetches native WebRTC at startup, so a first session needn't wait for it; a session tries again if this fails.
        modBus.addListener((FMLClientSetupEvent event) -> MsThreads.startDaemon("CMS WebRTC loader", () -> {
            try {
                Transport.loadNatives(ClientFiles.DIR.resolve("webrtc"));
            } catch (IOException | LinkageError e) {
                com.mojang.logging.LogUtils.getLogger().warn("Native WebRTC could not be set up; direct P2P will try again: {}", e.toString());
            }
        }));
    }

    /** This client's session in {@code host}'s room (its own, if it is the host), for what sends or receives over it; null if none. */
    public static Transport session(UUID host) {
        Seat seat = SEATS.get(host);
        return seat == null ? null : seat.transport;
    }

    /** Every session this client has open. */
    public static List<Transport> sessions() {
        return SEATS.values().stream().map(seat -> seat.transport).filter(Objects::nonNull).toList();
    }

    public static void media(Transport.Listener listener) {
        media = listener;
    }

    /** {@code listener} is told of each room's session as it opens, and with null as it closes. */
    public static void changed(BiConsumer<UUID, Transport> listener) {
        changed = listener;
    }

    /** Whether this client is in, connecting to, or awaiting a response for {@code host}'s room. */
    public static boolean active(UUID host) {
        Seat seat = SEATS.get(host);
        return seat != null && ((seat.wanted != 0 && seat.wanted != seat.session)
                || seat.transport == null || seat.transport.state() != Transport.State.CLOSED);
    }

    /** Whether this client is in {@code owner}'s room, or has now asked to be (to host it, if it is its own). */
    public static boolean connect(UUID owner) {
        if (active(owner)) {
            // Open, opening or asked for.
            return true;
        }
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            return false;
        }
        boolean host = owner.equals(mc.player.getUUID());
        if (host) {
            return request(P2p.Action.HOST, owner, "") != 0;
        }
        PlayerInfo player = mc.getConnection().getPlayerInfo(owner);
        if (player == null) {
            return false;
        }
        return request(P2p.Action.JOIN, owner, player.getProfile().getName()) != 0;
    }

    private static void registerCommands(RegisterClientCommandsEvent event) {
        // A client command under the server's /ms (and legacy /cms): NeoForge hands unmatched subcommands to the server.
        for (String root : List.of(MediaSystems.COMMAND, MediaSystems.LEGACY_COMMAND)) {
            event.getDispatcher().register(Commands.literal(root).then(Commands.literal("p2p")
                    .then(Commands.literal("host").executes(c -> request(P2p.Action.HOST, Minecraft.getInstance().player.getUUID(), "")))
                    .then(Commands.literal("join").then(Commands.argument("host", StringArgumentType.word())
                            .suggests((c, builder) -> SharedSuggestionProvider.suggest(players(), builder))
                            .executes(c -> join(StringArgumentType.getString(c, "host")))))
                    .then(Commands.literal("leave").executes(c -> leave()))
                    .then(Commands.literal("status").executes(c -> status()))
                    .then(Commands.literal("debug").executes(c -> {
                        say(Component.translatable(P2pOverlay.toggle() ? "media_systems.p2p.debug.on"
                                : "media_systems.p2p.debug.off"), false);
                        return 1;
                    }))
                    .then(Commands.literal("ping").executes(c -> {
                        List<Transport> open = sessions();
                        if (open.isEmpty()) {
                            say(Component.translatable("media_systems.p2p.none"), true);
                            return 0;
                        }
                        open.forEach(Transport::ping);
                        return 1;
                    }))));
        }
    }

    private static int join(String name) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        PlayerInfo host = findPlayer(connection, name);
        if (host == null || (mc.player != null && host.getProfile().getId().equals(mc.player.getUUID()))) {
            say(Component.translatable("media_systems.p2p.no_room", name), true);
            return 0;
        }
        return request(P2p.Action.JOIN, host.getProfile().getId(), host.getProfile().getName());
    }

    private static PlayerInfo findPlayer(ClientPacketListener connection, String name) {
        if (connection == null) {
            return null;
        }
        PlayerInfo exact = connection.getPlayerInfo(name);
        if (exact != null) {
            return exact;
        }
        for (PlayerInfo player : connection.getOnlinePlayers()) {
            if (player.getProfile().getName().equalsIgnoreCase(name)) {
                return player;
            }
        }
        return null;
    }

    /**
     * Asks the server to host, or to join {@code host}'s room, {@code name}'s. That room's session stays until the
     * server answers for this request, so a refused one (cooldown, no such room) keeps it.
     */
    static int request(P2p.Action action, UUID host, String name) {
        if (name.length() > P2p.MAX_HOST_NAME) {
            say(Component.translatable("media_systems.p2p.no_room", name), true);
            return 0;
        }
        int id = ++requests;
        Seat seat = SEATS.computeIfAbsent(host, h -> new Seat(id));
        seat.inflight.add(id);
        seat.wanted = id;
        server.accept(new P2p.Request(action, id, name));
        return 1;
    }

    /** Leaves every room and drops the requests in flight, whichever of them the server has as this player's. */
    static int leave() {
        SEATS.forEach((host, seat) -> {
            int open = seat.session;
            close(host, seat);
            if (open != 0) {
                server.accept(new P2p.Request(P2p.Action.LEAVE, open, ""));
            }
            for (int pending : seat.inflight.stream().sorted().toList()) {
                if (pending != open) {
                    server.accept(new P2p.Request(P2p.Action.LEAVE, pending, ""));
                }
            }
            seat.inflight.clear();
            seat.wanted = 0;
        });
        SEATS.clear();
        say(Component.translatable("media_systems.p2p.left"), false);
        return 1;
    }

    static void logout() {
        SEATS.forEach((host, seat) -> {
            close(host, seat);
            seat.inflight.clear();
            seat.wanted = 0;
        });
        SEATS.clear();
    }

    private static int status() {
        List<Transport> open = sessions();
        if (open.isEmpty()) {
            say(Component.translatable("media_systems.p2p.none"), false);
        }
        for (Transport t : open) {
            say(Component.translatable("media_systems.p2p.status." + (t.host() ? "host" : "viewer"),
                    t.state().name().toLowerCase(Locale.ROOT), t.connected().size(), mbps(t.budgetBps()), t.received()), false);
        }
        return 1;
    }

    /** The server's session assignment: opens its Transport in place of any earlier one, if still wanted. */
    static void session(P2p.Session packet) {
        int request = packet.request();
        Protocol.Session assigned = packet.session();
        UUID host = assigned.hostId();
        Seat seat = SEATS.get(host);
        if (seat == null || request < seat.first || request > seat.wanted || request <= seat.session) {
            return;
        }
        seat.inflight.removeIf(id -> id <= request);
        close(host, seat);
        seat.session = request;
        seat.sessionId = assigned.sessionId();
        Transport.Listener listener = new Transport.Listener() {
            @Override
            public void data(UUID from, byte[] payload) {
                Transport.Listener receiver = media;
                if (seat.session == request && receiver != null) {
                    receiver.data(from, payload);
                }
            }

            @Override
            public void control(UUID from, byte[] payload) {
                Transport.Listener receiver = media;
                if (seat.session == request && receiver != null) {
                    receiver.control(from, payload);
                }
            }

            @Override
            public void status(String message) {
                game.execute(() -> {
                    if (seat.session != request) {
                        return;
                    }
                    say(Component.literal(named(message)), false);
                    // A session that ended by itself frees this player's seat on the server too.
                    if (seat.transport != null && seat.transport.state() == Transport.State.CLOSED) {
                        ended(host, seat, request);
                    }
                });
            }
        };
        Consumer<Transport.Signal> signalSink = outgoing -> game.execute(() -> {
            if (seat.session == request && seat.sessionId == assigned.sessionId()) {
                server.accept(new P2p.ClientSignal(assigned.sessionId(), host, outgoing.peer(),
                        outgoing.kind(), outgoing.data(), outgoing.sdpMid(), outgoing.sdpMlineIndex()));
            }
        });
        CompletableFuture.supplyAsync(() -> open.open(assigned, listener, signalSink),
                task -> MsThreads.startDaemon("CMS P2P open", task))
                .whenComplete((opened, error) -> game.execute(() -> {
            if (seat.session != request || seat.sessionId != assigned.sessionId()) {
                // Left, logged out or replaced while it opened.
                if (opened != null) {
                    opened.close();
                }
            } else if (error != null) {
                say(Component.translatable("media_systems.p2p.natives_failed", Protocol.reason(error)), true);
                ended(host, seat, request);
            } else if (opened.state() == Transport.State.CLOSED) {
                ended(host, seat, request);
            } else {
                seat.transport = opened;
                changed.accept(host, opened);
                server.accept(new P2p.Ready(assigned.sessionId(), host));
            }
        }));
    }

    static void peers(P2p.Peers packet) {
        Transport transport = transportFor(packet.hostId(), packet.sessionId());
        if (transport != null) {
            transport.peers(packet.viewers());
        }
    }

    static void signal(P2p.ServerSignal packet) {
        Transport transport = transportFor(packet.hostId(), packet.sessionId());
        if (transport != null) {
            transport.signal(new Transport.Signal(packet.kind(), packet.from(), packet.data(),
                    packet.sdpMid(), packet.sdpMlineIndex()));
        }
    }

    static void closed(P2p.Closed packet) {
        Seat seat = SEATS.get(packet.hostId());
        if (seat == null || seat.sessionId != packet.sessionId()) {
            return;
        }
        if (seat.transport != null) {
            seat.transport.closed(packet.reason());
        } else if (seat.session != 0) {
            // Closed while natives were still loading.
            String reason = packet.reason();
            say(Component.literal(named(reason == null || reason.isBlank()
                    ? "The session closed." : "The session closed: " + reason)), false);
            ended(packet.hostId(), seat, seat.session);
        }
    }

    private static Transport transportFor(UUID hostId, long sessionId) {
        Seat seat = SEATS.get(hostId);
        return seat != null && seat.sessionId == sessionId ? seat.transport : null;
    }

    /** Request {@code request}'s session is over: the server frees this player's seat, unless it has a later request for it. */
    private static void ended(UUID host, Seat seat, int request) {
        close(host, seat);
        if (seat.wanted == request) {
            seat.wanted = 0;
            SEATS.remove(host, seat);
        }
        server.accept(new P2p.Request(P2p.Action.LEAVE, request, ""));
    }

    /** The server refused request {@code request}: its room keeps the session it had, or is asked for no longer. */
    static void notice(Component message, int request) {
        SEATS.forEach((host, seat) -> {
            seat.inflight.remove(request);
            if (seat.wanted == request && seat.session != request) {
                seat.wanted = seat.inflight.stream().mapToInt(Integer::intValue).max().orElse(seat.session);
                if (seat.wanted == 0 && seat.session == 0) {
                    SEATS.remove(host, seat);
                }
            }
        });
        say(message, true);
    }

    private static void close(UUID host, Seat seat) {
        seat.session = 0;
        seat.sessionId = 0;
        Transport open = seat.transport;
        if (open != null) {
            open.close();
            seat.transport = null;
            changed.accept(host, null);
        }
    }

    private static String named(String message) {
        ClientPacketListener connection = Minecraft.getInstance() == null ? null : Minecraft.getInstance().getConnection();
        if (connection != null) {
            for (PlayerInfo player : connection.getOnlinePlayers()) {
                message = message.replace(player.getProfile().getId().toString(), player.getProfile().getName());
            }
        }
        return message;
    }

    private static Iterable<String> players() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? List.of()
                : connection.getOnlinePlayers().stream().map(p -> p.getProfile().getName()).toList();
    }

    static String mbps(long bps) {
        return String.format(Locale.ROOT, "%.1f", bps / 1e6);
    }

    private static void say(Component message, boolean failure) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null) {
            mc.player.displayClientMessage(failure ? message.copy().withStyle(ChatFormatting.RED) : message, false);
        }
    }
}
