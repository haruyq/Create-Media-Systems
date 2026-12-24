package org.haruyq.mediasystems.p2p;

import org.haruyq.mediasystems.platform.MsLists;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The server's NeoForge-native P2P room manager and signaling router. */
class P2pServerTest {
    static final UUID HOST = P2pTest.HOST;
    static final UUID VIEWER = P2pTest.VIEWER;
    static final String HOST_CAND = "candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0";
    static final String RELAY_CAND = "candidate:3 1 udp 41885439 198.51.100.7 3478 typ relay raddr 192.168.1.2 rport 54321";

    final List<CustomPacketPayload> hostOut = new ArrayList<>();
    final List<CustomPacketPayload> viewerOut = new ArrayList<>();
    final AtomicLong now = new AtomicLong(1_000_000_000L);

    @BeforeEach
    void setup() {
        P2p.stunUrls = () -> List.of(Protocol.DEFAULT_STUN_URL);
        P2p.clock = now::get;
        P2p.start();
    }

    @AfterEach
    void reset() {
        P2p.stop();
        P2p.start();
        P2p.stunUrls = P2pFeature::stunUrls;
        P2p.clock = System::nanoTime;
    }

    @Test
    void opensRoomBroadcastsReadyPeersAndForwardsValidSignalsOnly() {
        P2p.Session hostSession = host(1);
        assertEquals(List.of(Protocol.DEFAULT_STUN_URL), hostSession.session().stunUrls());
        long sid = hostSession.session().sessionId();

        P2p.Session viewerSession = join(1);
        assertEquals(sid, viewerSession.session().sessionId());
        assertEquals(HOST, viewerSession.session().hostId());

        // Host becomes ready before viewer: sees empty viewers list.
        P2p.ready(HOST, new P2p.Ready(sid, HOST));
        assertEquals(new P2p.Peers(sid, HOST, List.of()), MsLists.last(hostOut));

        // Viewer becomes ready: host learns viewer, viewer only learns room is live (never other viewers).
        P2p.ready(VIEWER, new P2p.Ready(sid, HOST));
        assertEquals(new P2p.Peers(sid, HOST, List.of(VIEWER)), MsLists.last(hostOut));
        assertEquals(new P2p.Peers(sid, HOST, List.of()), MsLists.last(viewerOut));

        // Host sends OFFER -> viewer receives it.
        P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, VIEWER, P2p.SignalKind.OFFER, "v=0\r\n", "", 0));
        assertEquals(new P2p.ServerSignal(sid, HOST, HOST, P2p.SignalKind.OFFER, "v=0\r\n", "", 0), MsLists.last(viewerOut));

        // Viewer sends ANSWER -> host receives it.
        P2p.signal(VIEWER, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.ANSWER, "v=0\r\n", "", 0));
        assertEquals(new P2p.ServerSignal(sid, HOST, VIEWER, P2p.SignalKind.ANSWER, "v=0\r\n", "", 0), MsLists.last(hostOut));

        // Direct ICE candidate forwarded; relay candidate and wrong-direction messages dropped.
        int beforeViewer = viewerOut.size();
        int beforeHost = hostOut.size();
        P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, VIEWER, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        assertEquals(beforeViewer + 1, viewerOut.size());
        P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, VIEWER, P2p.SignalKind.ICE, RELAY_CAND, "0", 0));
        assertEquals(beforeViewer + 1, viewerOut.size(), "relay candidate must be dropped");
        P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, VIEWER, P2p.SignalKind.ANSWER, "v=0\r\n", "", 0));
        assertEquals(beforeViewer + 1, viewerOut.size(), "host cannot send answer");
        P2p.signal(VIEWER, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.OFFER, "v=0\r\n", "", 0));
        assertEquals(beforeHost, hostOut.size(), "viewer cannot send offer");

        // Viewer cannot signal another viewer.
        UUID third = new UUID(0, 3);
        List<CustomPacketPayload> thirdOut = new ArrayList<>();
        P2p.request(player(third, thirdOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        P2p.ready(third, new P2p.Ready(sid, HOST));
        int beforeThird = thirdOut.size();
        P2p.signal(VIEWER, new P2p.ClientSignal(sid, HOST, third, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        assertEquals(beforeThird, thirdOut.size(), "viewers never signal each other");
    }

    @Test
    void hostingAgainClosesOldRoomAndIgnoresOldLeave() {
        P2p.Session first = host(1);
        join(1);
        P2p.Session second = host(2);
        assertTrue(second.session().sessionId() > first.session().sessionId());
        assertInstanceOf(P2p.Closed.class, MsLists.last(viewerOut), "viewer of old room is told it closed");
        assertEquals(first.session().sessionId(), ((P2p.Closed) MsLists.last(viewerOut)).sessionId());

        // Old leave does not affect the new room.
        int countBefore = hostOut.size();
        P2p.leave(HOST, 1);
        assertEquals(countBefore, hostOut.size(), "old request's leave leaves new room untouched");
        // Another viewer can still join the new room.
        P2p.Session rejoined = join(2);
        assertEquals(second.session().sessionId(), rejoined.session().sessionId());
    }

    @Test
    void aHostJoinsAnothersRoomAndKeepsItsOwn() {
        P2p.Session hostRoom = host(1);
        P2p.request(player(VIEWER, viewerOut), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        P2p.Session viewerRoom = (P2p.Session) MsLists.last(viewerOut);

        // Mutual joining: each hosts their own room and views the other's.
        P2p.Session viewerInHost = join(2);
        assertEquals(hostRoom.session().sessionId(), viewerInHost.session().sessionId());
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.JOIN, 2, "Viewer"), VIEWER);
        P2p.Session hostInViewer = (P2p.Session) MsLists.last(hostOut);
        assertEquals(viewerRoom.session().sessionId(), hostInViewer.session().sessionId());

        // Leaving joined room leaves own hosted room alive.
        P2p.leave(VIEWER, 2);
        P2p.ready(HOST, new P2p.Ready(viewerRoom.session().sessionId(), VIEWER));
        P2p.ready(VIEWER, new P2p.Ready(viewerRoom.session().sessionId(), VIEWER));
        assertEquals(new P2p.Peers(viewerRoom.session().sessionId(), VIEWER, List.of(HOST)), MsLists.last(viewerOut));

        // Logging out closes own room and leaves joined rooms.
        P2p.logout(VIEWER);
        assertInstanceOf(P2p.Closed.class, MsLists.last(hostOut));
    }

    @Test
    void rateLimitKicksAbusiveSignaler() {
        long sid = host(1).session().sessionId();
        join(1);
        P2p.ready(HOST, new P2p.Ready(sid, HOST));
        P2p.ready(VIEWER, new P2p.Ready(sid, HOST));
        for (int i = 0; i <= P2p.RATE_MESSAGES; i++) {
            P2p.signal(VIEWER, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        }
        assertInstanceOf(P2p.Closed.class, MsLists.last(viewerOut), "viewer exceeding rate limit is removed");
        assertEquals(new P2p.Peers(sid, HOST, List.of()), MsLists.last(hostOut), "host sees kicked viewer removed");
    }

    @Test
    void usesOverriddenStunUrlsAndAllowsEmptyForLan() {
        P2p.stunUrls = () -> List.of("stun:custom.example.com:3478", "turn:bad.example.com:3478");
        P2p.Session custom = host(1);
        assertEquals(List.of("stun:custom.example.com:3478"), custom.session().stunUrls());

        P2p.stunUrls = List::of;
        P2p.Session lan = host(2);
        assertEquals(List.of(), lan.session().stunUrls());
    }

    @Test
    void stoppingClosesRoomsAndRefusesNewOnes() {
        long sid = host(1).session().sessionId();
        join(1);
        P2p.stop();
        assertInstanceOf(P2p.Closed.class, MsLists.last(viewerOut));
        assertEquals(sid, ((P2p.Closed) MsLists.last(viewerOut)).sessionId());
        hostOut.clear();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, 2, ""), null);
        assertInstanceOf(P2p.Notice.class, hostOut.get(0), "nothing opens while stopping");
    }

    private P2p.Session host(int request) {
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, request, ""), null);
        return (P2p.Session) MsLists.last(hostOut);
    }

    private P2p.Session join(int request) {
        P2p.request(player(VIEWER, viewerOut), new P2p.Request(P2p.Action.JOIN, request, "Host"), HOST);
        return (P2p.Session) MsLists.last(viewerOut);
    }

    private static P2p.Player player(UUID id, List<CustomPacketPayload> sent) {
        return new P2p.Player(id, () -> false, sent::add);
    }
}
