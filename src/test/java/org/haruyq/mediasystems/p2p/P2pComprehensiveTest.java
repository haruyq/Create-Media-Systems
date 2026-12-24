package org.haruyq.mediasystems.p2p;

import org.haruyq.mediasystems.platform.MsLists;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import org.haruyq.mediasystems.disc.DiscSource;
import org.haruyq.mediasystems.disc.DiscStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import dev.onvoid.webrtc.PeerConnectionFactory;
import dev.onvoid.webrtc.RTCConfiguration;
import dev.onvoid.webrtc.RTCDataChannelBuffer;
import dev.onvoid.webrtc.RTCIceServer;
import dev.onvoid.webrtc.RTCPeerConnection;
import dev.onvoid.webrtc.media.audio.HeadlessAudioDeviceModule;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Exhaustive local P2P verification: STUN validation against real native WebRTC, multi-viewer sessions,
 * mutual hosting, viewer churn & rate limits, malformed signaling & frames, client/server request races,
 * timeouts, backpressure, pacing feedback, screen-share multicast, DiscStream over P2P, and abrupt peer teardown.
 */
class P2pComprehensiveTest {
    static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-000000000101");
    static final UUID VIEWER_A = UUID.fromString("00000000-0000-0000-0000-000000000201");
    static final UUID VIEWER_B = UUID.fromString("00000000-0000-0000-0000-000000000202");
    static final UUID VIEWER_C = UUID.fromString("00000000-0000-0000-0000-000000000203");
    static final String HOST_CAND = "candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0";

    final AtomicLong now = new AtomicLong(1_000_000_000L);

    @BeforeEach
    void setUp() {
        P2p.stunUrls = () -> List.of(Protocol.DEFAULT_STUN_URL);
        P2p.clock = now::get;
        P2p.start();
        Transport.connectTimeoutNanos = TimeUnit.SECONDS.toNanos(30);
    }

    @AfterEach
    void tearDown() {
        Transport.connectTimeoutNanos = TimeUnit.SECONDS.toNanos(30);
        P2p.stop();
        P2p.start();
        P2p.stunUrls = P2pFeature::stunUrls;
        P2p.clock = System::nanoTime;
        P2pClient.logout();
    }

    /** Verifies every URL accepted and normalized by Protocol is accepted by real native WebRTC, and malformed ones are rejected. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void rejectsEveryStunUrlThatWebRtcCannotAccept() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> candidates = List.of(
                "stun::3478",
                "stun:host:99999",
                "stun:host:abc",
                "stun:host:0",
                "stun:host:-1",
                "stun:host?transport=tcp",
                "stun:user@host:3478",
                "stun:[::1",
                "stun:[:::]:3478",
                "stun:[::1::2]:3478",
                "stun:host:3478:extra",
                "stun:host:",
                "stun:host:65536",
                "stun:..bad:3478",
                "stun:-bad:3478",
                "stun:[::1]:3478",
                "stun:[::1]",
                "stun:host:1",
                "stun:host:65535",
                "STUN:stun.l.google.com:19302",
                " stun:stun.cloudflare.com:3478 ",
                "stun:stun.cloudflare.com:3478",
                "stun:stun.l.google.com:19302",
                "stun:127.0.0.1:3478",
                "stun:[2001:db8::1]:3478",
                "stun:stun.example.com");
        HeadlessAudioDeviceModule audio = new HeadlessAudioDeviceModule();
        PeerConnectionFactory factory = new PeerConnectionFactory(audio);
        List<String> mismatches = new ArrayList<>();
        try {
            for (String url : candidates) {
                String normalized = Protocol.normalizeStunUrl(url);
                assertEquals(normalized != null, Protocol.isValidStunUrl(url), "isValidStunUrl must match normalizeStunUrl");
                if (normalized == null) {
                    continue;
                }
                boolean acceptedByWebRtc;
                try {
                    RTCConfiguration config = new RTCConfiguration();
                    RTCIceServer server = new RTCIceServer();
                    server.urls.add(normalized);
                    config.iceServers.add(server);
                    config.portAllocatorConfig.setDisableRelay(true);
                    RTCPeerConnection pc = factory.createPeerConnection(config, candidate -> {});
                    acceptedByWebRtc = pc != null;
                    if (pc != null) {
                        pc.close();
                    }
                } catch (Throwable t) {
                    acceptedByWebRtc = false;
                }
                if (!acceptedByWebRtc) {
                    mismatches.add(url + " -> " + normalized + " (WebRTC REJECTED!)");
                }
            }
        } finally {
            factory.dispose();
            audio.dispose();
        }
        assertEquals(List.of(), mismatches, "Normalized STUN URLs must always be accepted by WebRTC");
        assertEquals("stun:stun.l.google.com:19302", Protocol.normalizeStunUrl("STUN:stun.l.google.com:19302"));
        assertEquals("stun:stun.cloudflare.com:3478", Protocol.normalizeStunUrl(" stun:stun.cloudflare.com:3478 "));
        assertNull(Protocol.normalizeStunUrl("stun::3478"));
        assertNull(Protocol.normalizeStunUrl("stun:host:0"));
        assertNull(Protocol.normalizeStunUrl("stun:host:65536"));
        assertNull(Protocol.normalizeStunUrl("stun:host:abc"));
        assertNull(Protocol.normalizeStunUrl("stun:host?transport=tcp"));
        assertNull(Protocol.normalizeStunUrl("stun:user@host:3478"));
    }

    @Test
    void protocolValidationRejectsControlCharsNonAsciiAndInvalidSessions() {
        assertFalse(Protocol.isValidSdp("v=0\r\n\0a=end\r\n"), "NUL byte in SDP must be rejected");
        assertFalse(Protocol.isValidSdp("v=0\r\n\u0007a=bell\r\n"), "control char in SDP must be rejected");
        assertFalse(Protocol.isValidSdp("v=0\r\na=日本語\r\n"), "non-ASCII in SDP must be rejected");
        assertFalse(Protocol.isDirectCandidate(HOST_CAND + " 日本語"), "non-ASCII in candidate must be rejected");
        assertFalse(Protocol.isDirectCandidate(HOST_CAND + "\r\n"), "CRLF in candidate must be rejected");
        assertFalse(Protocol.isValidSdpMid("mid\u0000"), "NUL in sdpMid must be rejected");
        assertFalse(Protocol.isValidSdpMid("日本語"), "non-ASCII in sdpMid must be rejected");
        assertFalse(Protocol.isValidMlineIndex(-1));
        assertFalse(Protocol.isValidMlineIndex(Protocol.MAX_MLINE_INDEX));
        assertTrue(Protocol.isValidMlineIndex(0));
        assertTrue(Protocol.isValidMlineIndex(Protocol.MAX_MLINE_INDEX - 1));

        // Session normalizes STUN URLs and enforces host/peerId consistency.
        Protocol.Session normalized = new Protocol.Session(1, HOST, HOST, true, List.of(" STUN:stun.l.google.com:19302 "));
        assertEquals(List.of("stun:stun.l.google.com:19302"), normalized.stunUrls());
        assertThrows(IllegalArgumentException.class, () -> new Protocol.Session(1, VIEWER_A, HOST, true, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Protocol.Session(1, HOST, HOST, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Protocol.Session(1, HOST, HOST, true, List.of("stun::3478")));
    }

    @Test
    void enforcesRoomAndViewerCapacityLimits() {
        List<List<CustomPacketPayload>> hosts = new ArrayList<>();
        for (int i = 0; i < P2p.MAX_ROOMS; i++) {
            UUID id = new UUID(1, i + 1);
            List<CustomPacketPayload> out = new ArrayList<>();
            hosts.add(out);
            P2p.request(player(id, out), new P2p.Request(P2p.Action.HOST, 1, ""), null);
            assertInstanceOf(P2p.Session.class, MsLists.last(out), "room " + i + " should open");
        }
        UUID overflowHost = new UUID(1, 999);
        List<CustomPacketPayload> overflowOut = new ArrayList<>();
        P2p.request(player(overflowHost, overflowOut), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        assertInstanceOf(P2p.Notice.class, MsLists.last(overflowOut), "65th room must fail with Notice");

        UUID firstHost = new UUID(1, 1);
        P2p.request(player(firstHost, hosts.get(0)), new P2p.Request(P2p.Action.HOST, 2, ""), null);
        assertInstanceOf(P2p.Session.class, MsLists.last(hosts.get(0)), "re-hosting at MAX_ROOMS must succeed");

        for (int i = 0; i < P2p.MAX_VIEWERS; i++) {
            UUID viewer = new UUID(2, i + 1);
            List<CustomPacketPayload> out = new ArrayList<>();
            P2p.request(player(viewer, out), new P2p.Request(P2p.Action.JOIN, 1, "Host"), firstHost);
            assertInstanceOf(P2p.Session.class, MsLists.last(out), "viewer " + i + " should join");
        }
        UUID extraViewer = new UUID(2, 999);
        List<CustomPacketPayload> extraOut = new ArrayList<>();
        P2p.request(player(extraViewer, extraOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), firstHost);
        assertInstanceOf(P2p.Notice.class, MsLists.last(extraOut), "17th viewer must fail with Notice");

        UUID existingViewer = new UUID(2, 1);
        List<CustomPacketPayload> rejoinOut = new ArrayList<>();
        P2p.request(player(existingViewer, rejoinOut), new P2p.Request(P2p.Action.JOIN, 2, "Host"), firstHost);
        assertInstanceOf(P2p.Session.class, MsLists.last(rejoinOut), "existing viewer rejoining full room must succeed");
    }

    @Test
    void sequentialViewerChurnDoesNotTriggerHostRateLimit() {
        List<CustomPacketPayload> hostOut = new ArrayList<>();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        long sid = ((P2p.Session) MsLists.last(hostOut)).session().sessionId();
        P2p.ready(HOST, new P2p.Ready(sid, HOST));

        for (int i = 0; i < 4; i++) {
            UUID v = new UUID(3, i + 1);
            List<CustomPacketPayload> vOut = new ArrayList<>();
            P2p.request(player(v, vOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
            P2p.ready(v, new P2p.Ready(sid, HOST));
            P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, v, P2p.SignalKind.OFFER, "v=0\r\n", "", 0));
            for (int c = 0; c < 24; c++) {
                P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, v, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
            }
            assertEquals(25, vOut.stream().filter(P2p.ServerSignal.class::isInstance).count(),
                    "viewer " + i + " should receive all 25 signals");
            P2p.leave(v, 1);
        }
        assertTrue(hostOut.stream().noneMatch(P2p.Closed.class::isInstance),
                "legitimate viewer churn must NOT close the host's room: " + hostOut);
    }

    @Test
    void hostRateLimitStillKicksAbusiveHostSpammingOneViewerOrFakeTargets() {
        List<CustomPacketPayload> hostOut = new ArrayList<>();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        long sid = ((P2p.Session) MsLists.last(hostOut)).session().sessionId();
        P2p.ready(HOST, new P2p.Ready(sid, HOST));

        for (int i = 0; i <= P2p.RATE_MESSAGES; i++) {
            P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, UUID.randomUUID(), P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        }
        assertInstanceOf(P2p.Closed.class, MsLists.last(hostOut), "host spamming fake targets must be closed");

        // Also test spamming a single viewer past RATE_MESSAGES even when multiple viewers are present.
        hostOut.clear();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, 2, ""), null);
        long sid2 = ((P2p.Session) MsLists.last(hostOut)).session().sessionId();
        List<CustomPacketPayload> v1Out = new ArrayList<>(), v2Out = new ArrayList<>();
        P2p.request(player(VIEWER_A, v1Out), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        P2p.request(player(VIEWER_B, v2Out), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        P2p.ready(HOST, new P2p.Ready(sid2, HOST));
        P2p.ready(VIEWER_A, new P2p.Ready(sid2, HOST));
        P2p.ready(VIEWER_B, new P2p.Ready(sid2, HOST));
        for (int i = 0; i <= P2p.RATE_MESSAGES; i++) {
            P2p.signal(HOST, new P2p.ClientSignal(sid2, HOST, VIEWER_A, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        }
        assertInstanceOf(P2p.Closed.class, MsLists.last(hostOut), "host spamming one viewer must still be closed");
    }

    @Test
    void rateLimitEnforcesByteCapAndResetsWindow() {
        List<CustomPacketPayload> hostOut = new ArrayList<>();
        List<CustomPacketPayload> viewerOut = new ArrayList<>();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        long sid = ((P2p.Session) MsLists.last(hostOut)).session().sessionId();
        P2p.request(player(VIEWER_A, viewerOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        P2p.ready(HOST, new P2p.Ready(sid, HOST));
        P2p.ready(VIEWER_A, new P2p.Ready(sid, HOST));

        for (int i = 0; i < P2p.RATE_MESSAGES; i++) {
            P2p.signal(VIEWER_A, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        }
        assertTrue(viewerOut.stream().noneMatch(P2p.Closed.class::isInstance));

        now.addAndGet(P2p.RATE_WINDOW_NANOS + 1);
        for (int i = 0; i < P2p.RATE_MESSAGES; i++) {
            P2p.signal(VIEWER_A, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.ICE, HOST_CAND, "0", 0));
        }
        assertTrue(viewerOut.stream().noneMatch(P2p.Closed.class::isInstance), "quota should reset after window");

        // Byte cap (128 KB) triggers before 64 messages when sending large SDPs.
        now.addAndGet(P2p.RATE_WINDOW_NANOS + 1);
        String bigSdp = "v=0\r\n" + "a=".concat("x".repeat(40 * 1024)) + "\r\n";
        for (int i = 0; i < 4; i++) {
            P2p.signal(VIEWER_A, new P2p.ClientSignal(sid, HOST, HOST, P2p.SignalKind.ANSWER, bigSdp, "", 0));
        }
        assertInstanceOf(P2p.Closed.class, MsLists.last(viewerOut), "viewer exceeding byte cap must be removed");
    }

    @Test
    void concurrentRequestsAndCooldownDoNotLeakZombieServerRoom() throws Exception {
        List<CustomPacketPayload> c2s = new CopyOnWriteArrayList<>();
        AtomicInteger opens = new AtomicInteger();
        P2pClient.game = Runnable::run;
        P2pClient.server = c2s::add;
        P2pClient.open = (session, listener, signal) -> {
            opens.incrementAndGet();
            throw new IllegalStateException("stop before native");
        };
        P2pClient.logout();

        P2pClient.request(P2p.Action.HOST, HOST, "");
        int req1 = ((P2p.Request) MsLists.last(c2s)).id();
        P2pClient.request(P2p.Action.HOST, HOST, "");
        int req2 = ((P2p.Request) MsLists.last(c2s)).id();
        assertTrue(P2pClient.active(HOST));

        List<CustomPacketPayload> hostOut = new ArrayList<>();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, req1, ""), null);
        P2p.Session session1 = (P2p.Session) MsLists.last(hostOut);

        P2pClient.session(session1);
        await(() -> opens.get() == 1 && c2s.stream().anyMatch(p -> p instanceof P2p.Request r && r.action() == P2p.Action.LEAVE && r.id() == req1),
                5_000, c2s);
        P2pClient.notice(Component.literal("cooldown"), req2);
        assertFalse(P2pClient.active(HOST), "seat must be inactive once session1 failed and req2 was refused");

        for (CustomPacketPayload p : c2s) {
            if (p instanceof P2p.Request r && r.action() == P2p.Action.LEAVE) {
                P2p.leave(HOST, r.id());
            }
        }
        List<CustomPacketPayload> viewerOut = new ArrayList<>();
        P2p.request(player(VIEWER_A, viewerOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        assertInstanceOf(P2p.Notice.class, MsLists.last(viewerOut),
                "server must not keep a zombie room after Session(1) + Notice(2)");
    }

    @Test
    void leaveWithMultipleInFlightRequestsFreesTheAcceptedOne() {
        List<CustomPacketPayload> c2s = new CopyOnWriteArrayList<>();
        P2pClient.game = Runnable::run;
        P2pClient.server = c2s::add;
        P2pClient.open = (session, listener, signal) -> {
            throw new IllegalStateException("unused");
        };
        P2pClient.logout();

        P2pClient.request(P2p.Action.HOST, HOST, "");
        int req1 = ((P2p.Request) MsLists.last(c2s)).id();
        P2pClient.request(P2p.Action.HOST, HOST, "");

        List<CustomPacketPayload> hostOut = new ArrayList<>();
        P2p.request(player(HOST, hostOut), new P2p.Request(P2p.Action.HOST, req1, ""), null);

        c2s.clear();
        P2pClient.leave();
        assertFalse(P2pClient.active(HOST));
        for (CustomPacketPayload p : c2s) {
            if (p instanceof P2p.Request r && r.action() == P2p.Action.LEAVE) {
                P2p.leave(HOST, r.id());
            }
        }

        List<CustomPacketPayload> viewerOut = new ArrayList<>();
        P2p.request(player(VIEWER_A, viewerOut), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        assertInstanceOf(P2p.Notice.class, MsLists.last(viewerOut),
                "leave() must send LEAVE for earlier in-flight request " + req1 + " too; sent=" + c2s);
    }

    @Test
    void noticeMarksSeatInactiveImmediatelySoCallersFailFast() {
        List<CustomPacketPayload> c2s = new CopyOnWriteArrayList<>();
        P2pClient.game = Runnable::run;
        P2pClient.server = c2s::add;
        P2pClient.logout();

        assertFalse(P2pClient.active(HOST));
        P2pClient.request(P2p.Action.JOIN, HOST, "Host");
        int req = ((P2p.Request) MsLists.last(c2s)).id();
        assertTrue(P2pClient.active(HOST));
        P2pClient.notice(Component.literal("no room"), req);
        assertFalse(P2pClient.active(HOST), "refused request must deactivate seat immediately");
    }

    @Test
    void allPayloadsRoundTripAtBoundaries() {
        P2p.Request req = new P2p.Request(P2p.Action.JOIN, 123456, "PlayerName123456");
        assertEquals(req, roundTrip(P2p.Request.CODEC, req));

        P2p.Ready ready = new P2p.Ready(Long.MAX_VALUE / 2, HOST);
        assertEquals(ready, roundTrip(P2p.Ready.CODEC, ready));

        List<UUID> sixteenViewers = new ArrayList<>();
        for (int i = 0; i < P2p.MAX_VIEWERS; i++) {
            sixteenViewers.add(new UUID(0, i + 1));
        }
        P2p.Peers peers = new P2p.Peers(42, HOST, sixteenViewers);
        assertEquals(peers, roundTrip(P2p.Peers.CODEC, peers));

        P2p.Closed closed = new P2p.Closed(42, HOST, "Too many signaling messages");
        assertEquals(closed, roundTrip(P2p.Closed.CODEC, closed));
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void viewerTimesOutCleanlyWhenHostNeverSendsOffer() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        Transport.connectTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(400);
        List<String> log = new CopyOnWriteArrayList<>();
        Transport viewer = new Transport(new Protocol.Session(1, VIEWER_A, HOST, false, List.of()), log::add, sig -> {}, () -> {});
        try {
            viewer.peers(List.of());
            await(() -> viewer.state() == Transport.State.CLOSED, 5_000, log);
            assertTrue(viewer.awaitClosed(5_000));
            assertTrue(log.stream().anyMatch(s -> s.contains("host did not answer")), "expected no-offer timeout message: " + log);
        } finally {
            viewer.close();
            viewer.awaitClosed(5_000);
        }
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void hostDropsUnresponsiveViewerAfterTimeoutAndStaysConnected() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        Transport.connectTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(400);
        List<String> log = new CopyOnWriteArrayList<>();
        Transport host = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), log::add, sig -> {}, () -> {});
        try {
            host.peers(List.of(VIEWER_A));
            await(() -> log.stream().anyMatch(s -> s.contains("Could not connect directly")), 5_000, log);
            assertEquals(Transport.State.CONNECTED, host.state(), "host must stay open when one viewer times out");
            assertTrue(host.links().isEmpty(), "timed out viewer link must be removed");
        } finally {
            host.close();
            assertTrue(host.awaitClosed(5_000));
        }
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void abruptPeerDisconnectIsDetectedByBothSides() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> log = new CopyOnWriteArrayList<>();
        // 1) Viewer closes abruptly -> Host drops its link.
        Transport[] pair1 = openPair(log);
        try {
            pair1[1].close();
            assertTrue(pair1[1].awaitClosed(5_000));
            await(() -> pair1[0].connected().isEmpty(), 10_000, log);
            assertEquals(Transport.State.CONNECTED, pair1[0].state(), "host stays up when viewer disconnects");
        } finally {
            pair1[0].close();
            pair1[1].close();
            pair1[0].awaitClosed(5_000);
            pair1[1].awaitClosed(5_000);
        }

        // 2) Host closes abruptly -> Viewer shuts down cleanly.
        Transport[] pair2 = openPair(log);
        try {
            pair2[0].close();
            assertTrue(pair2[0].awaitClosed(5_000));
            await(() -> pair2[1].state() == Transport.State.CLOSED, 10_000, log);
            assertTrue(pair2[1].awaitClosed(5_000));
        } finally {
            pair2[0].close();
            pair2[1].close();
            pair2[0].awaitClosed(5_000);
            pair2[1].awaitClosed(5_000);
        }
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void maliciousAndInvalidDataChannelFramesAreHandledSafely() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> log = new CopyOnWriteArrayList<>();
        AtomicInteger hostDataCount = new AtomicInteger();
        AtomicInteger hostControlCount = new AtomicInteger();
        AtomicInteger viewerControlCount = new AtomicInteger();
        Transport[] peers = new Transport[2];
        peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { hostDataCount.incrementAndGet(); }
            @Override public void control(UUID from, byte[] payload) { hostControlCount.incrementAndGet(); }
            @Override public void status(String m) { log.add("H: " + m); }
        }, sig -> peers[1].signal(new Transport.Signal(sig.kind(), HOST, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        peers[1] = new Transport(new Protocol.Session(1, VIEWER_A, HOST, false, List.of()), new Transport.Listener() {
            @Override public void control(UUID from, byte[] payload) { viewerControlCount.incrementAndGet(); }
            @Override public void status(String m) { log.add("V: " + m); }
        }, sig -> peers[0].signal(new Transport.Signal(sig.kind(), VIEWER_A, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        try {
            peers[1].peers(List.of());
            peers[0].peers(List.of(VIEWER_A));
            await(() -> peers[0].connected().equals(List.of(VIEWER_A)) && peers[1].connected().equals(List.of(HOST)), 15_000, log);
            await(() -> peers[0].links().get(0).measured(), 10_000, log);

            // Argument bounds checks
            assertThrows(IllegalArgumentException.class, () -> peers[0].send(new byte[Transport.MAX_PAYLOAD + 1]));
            assertThrows(IllegalArgumentException.class, () -> peers[0].send(VIEWER_A, new byte[Transport.MAX_PAYLOAD + 1]));
            assertThrows(IllegalArgumentException.class, () -> peers[1].control(HOST, new byte[257]));
            assertDoesNotThrow(() -> peers[0].sound(null));
            assertDoesNotThrow(() -> peers[0].sound(new byte[10]));

            // Send raw bad frames directly over viewer's DataChannel to host:
            long measuredBefore = peers[0].budgetBps();
            synchronized (peers[1]) {
                var ch = peers[1].links.get(HOST).channel;
                // Empty frame
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(new byte[0]), true));
                // Unknown type
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(new byte[] {99, 1, 2}), true));
                // Viewer trying to send DATA (type 0) to host
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(new byte[] {0, 1, 2, 3}), true));
                // Oversized CONTROL (> 256 bytes body, total 258)
                byte[] bigCtrl = new byte[258];
                bigCtrl[0] = 3;
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(bigCtrl), true));
                // Duplicate/spoofed PROBE_REPORT (type 5) with huge values
                byte[] spoofProbe = new byte[17];
                spoofProbe[0] = 5;
                ByteBuffer.wrap(spoofProbe, 1, 16).putLong(Long.MAX_VALUE).putLong(1L);
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(spoofProbe), true));
                // Valid control afterwards to prove channel stayed alive & synchronized!
                ch.send(new RTCDataChannelBuffer(ByteBuffer.wrap(new byte[] {3, 42}), true));
            }
            await(() -> hostControlCount.get() == 1, 5_000, log);
            assertEquals(0, hostDataCount.get(), "host must ignore DATA from viewer");
            assertEquals(0, peers[0].received(), "host must not count DATA from viewer");
            assertEquals(measuredBefore, peers[0].budgetBps(), "spoofed second PROBE_REPORT must be ignored");

            // Host sends valid CONTROL to viewer, plus bad frames
            assertTrue(peers[0].control(VIEWER_A, new byte[] {7, 8}));
            await(() -> viewerControlCount.get() == 1, 5_000, log);
        } finally {
            peers[0].close();
            peers[1].close();
            assertTrue(peers[0].awaitClosed(5_000));
            assertTrue(peers[1].awaitClosed(5_000));
        }
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void atomicBroadcastBackpressureAndDeliveredRateAdaptation() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        P2p.stunUrls = List::of;
        List<String> log = new CopyOnWriteArrayList<>();
        Map<UUID, Transport> transports = new ConcurrentHashMap<>();
        ByteArrayOutputStream gotA = new ByteArrayOutputStream();
        ByteArrayOutputStream gotB = new ByteArrayOutputStream();
        Transport host = openThroughRouter(HOST, HOST, true, 1, transports, log, log::add);
        Transport vA = openThroughRouter(VIEWER_A, HOST, false, 1, transports, log, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { synchronized (gotA) { gotA.writeBytes(payload); } }
            @Override public void status(String m) { log.add(m); }
        });
        Transport vB = openThroughRouter(VIEWER_B, HOST, false, 1, transports, log, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { synchronized (gotB) { gotB.writeBytes(payload); } }
            @Override public void status(String m) { log.add(m); }
        });
        try {
            await(() -> host.connected().size() == 2 && vA.connected().equals(List.of(HOST)) && vB.connected().equals(List.of(HOST)),
                    20_000, log);
            await(() -> host.links().stream().allMatch(l -> l.open() && l.measured()), 10_000, log);

            // Set both links to 20 Mbps probe ceiling, then test delivered() slow-down and recovery.
            synchronized (host) {
                long probedAt = System.nanoTime() - TimeUnit.SECONDS.toNanos(10);
                for (Transport.Link link : host.links.values()) {
                    link.rate.probed(2_500_000, 1_000_000_000L); // 16 Mbps ceiling
                    link.probedAt = probedAt;
                }
            }
            await(() -> host.budgetBps() == 16_000_000, 2_000, log);
            // Report slow delivery on VIEWER_A (4 MB in 8 s -> ~3.6 Mbps)
            host.delivered(VIEWER_A, 4_000_000, 8_000_000_000L);
            await(() -> host.budgetBps() == 3_600_000, 2_000, log);
            // Report fast delivery on VIEWER_A -> recovers upward
            host.delivered(VIEWER_A, 1_000_000, 1_000_000_000L);
            await(() -> host.budgetBps() > 3_600_000, 2_000, log);

            // Fill VIEWER_A's queue to MAX_QUEUED so broadcast send(byte[]) returns false and queues for NEITHER,
            // while unicast send(VIEWER_B, ...) STILL succeeds!
            byte[] block = new byte[Transport.MAX_PAYLOAD];
            synchronized (host) {
                host.links.get(VIEWER_A).rate.probed(62_500, 1_000_000_000L); // 0.5 Mbps (slow drain)
            }
            while (host.send(VIEWER_A, block)) {
                // fill VIEWER_A queue until a full-size payload no longer fits
            }
            int bSizeBefore = gotB.size();
            assertFalse(host.send(block), "broadcast must fail atomically when any viewer queue cannot fit payload");
            assertTrue(host.send(VIEWER_B, new byte[] {5, 6, 7, 8}), "unicast to unblocked viewer must still succeed");
            await(() -> { synchronized (gotB) { return gotB.size() == bSizeBefore + 4; } }, 5_000, log);
            byte[] tail = gotB.toByteArray();
            assertArrayEquals(new byte[] {5, 6, 7, 8}, Arrays.copyOfRange(tail, bSizeBefore, tail.length));
        } finally {
            vA.close();
            vB.close();
            host.close();
            assertTrue(host.awaitClosed(5_000));
            assertTrue(vA.awaitClosed(5_000));
            assertTrue(vB.awaitClosed(5_000));
        }
    }

    /** Full local DiscStream + P2p + WebRTC integration with 1 host and 2 concurrent viewers (no external FFmpeg fixture needed). */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void discStreamServesMultipleViewersOverP2pWithAcks() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        P2p.stunUrls = List::of;
        UUID sourceId = UUID.randomUUID();
        List<String> log = new CopyOnWriteArrayList<>();
        Map<UUID, Transport> transports = new ConcurrentHashMap<>();
        DiscStream[] streams = new DiscStream[3];

        Transport hostT = openThroughRouter(HOST, HOST, true, 1, transports, log, new Transport.Listener() {
            @Override public void control(UUID from, byte[] payload) { if (streams[0] != null) streams[0].control(from, payload); }
            @Override public void status(String m) { log.add("H: " + m); }
        });
        Transport vAT = openThroughRouter(VIEWER_A, HOST, false, 1, transports, log, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { if (streams[1] != null) streams[1].data(from, payload); }
            @Override public void status(String m) { log.add("A: " + m); }
        });
        Transport vBT = openThroughRouter(VIEWER_B, HOST, false, 1, transports, log, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { if (streams[2] != null) streams[2].data(from, payload); }
            @Override public void status(String m) { log.add("B: " + m); }
        });

        DiscSource dummySource = new DiscSource("unused", Path.of("."), true, 1, 40.0, null);
        byte[][] fakeSegments = new byte[10][];
        Random rng = new Random(7);
        for (int i = 0; i < fakeSegments.length; i++) {
            fakeSegments[i] = new byte[128 * 1024 + i * 1024];
            rng.nextBytes(fakeSegments[i]);
        }

        HttpClient http = HttpClient.newHttpClient();
        try (DiscStream hostStream = streams[0] = new DiscStream(hostT, sourceId, dummySource, log::add);
             DiscStream viewA = streams[1] = new DiscStream(vAT, sourceId, null, log::add);
             DiscStream viewB = streams[2] = new DiscStream(vBT, sourceId, null, log::add)) {
            seedSegments(hostStream, fakeSegments);
            await(() -> hostT.connected().size() == 2 && vAT.connected().equals(List.of(HOST)) && vBT.connected().equals(List.of(HOST)),
                    20_000, log);
            await(() -> hostT.links().stream().allMatch(l -> l.open() && l.measured()), 10_000, log);

            // Both viewers prepare concurrently at different positions!
            CompletableFuture<URI> prepA = CompletableFuture.supplyAsync(() -> {
                try { return viewA.prepare(0); } catch (Exception e) { throw new RuntimeException(e); }
            });
            CompletableFuture<URI> prepB = CompletableFuture.supplyAsync(() -> {
                try { return viewB.prepare(16); } catch (Exception e) { throw new RuntimeException(e); }
            });
            URI uriA = prepA.get(30, TimeUnit.SECONDS);
            URI uriB = prepB.get(30, TimeUnit.SECONDS);
            assertEquals(40.0, viewA.duration());
            assertEquals(40.0, viewB.duration());

            // Verify exact byte integrity for both viewers across different segments.
            for (int seg : List.of(0, 1, 2)) {
                var resp = http.send(HttpRequest.newBuilder(uriA.resolve(seg + ".ts")).build(), HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, resp.statusCode());
                assertArrayEquals(fakeSegments[seg], resp.body(), "Viewer A segment " + seg);
            }
            for (int seg : List.of(0, 4, 5, 6)) {
                var resp = http.send(HttpRequest.newBuilder(uriB.resolve(seg + ".ts")).build(), HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, resp.statusCode());
                assertArrayEquals(fakeSegments[seg], resp.body(), "Viewer B segment " + seg);
            }
            assertEquals(0, viewA.stats().failures());
            assertEquals(0, viewB.stats().failures());
            assertTrue(vAT.received() >= fakeSegments[0].length + fakeSegments[1].length + fakeSegments[2].length);
            assertTrue(vBT.received() >= fakeSegments[0].length + fakeSegments[4].length + fakeSegments[5].length);
        } finally {
            org.haruyq.mediasystems.platform.MsThreads.closeHttpClient(http);
            vAT.close();
            vBT.close();
            hostT.close();
            assertTrue(hostT.awaitClosed(5_000));
            assertTrue(vAT.awaitClosed(5_000));
            assertTrue(vBT.awaitClosed(5_000));
        }
    }

    /** Multi-viewer end-to-end over P2p router: 1 host + 3 viewers, broadcast, unicast, control, leave & rejoin, screen multicast. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void multiViewerBroadcastUnicastChurnRejoinAndScreenMulticast() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        P2p.stunUrls = List::of;
        List<String> log = new CopyOnWriteArrayList<>();
        Map<UUID, Transport> transports = new ConcurrentHashMap<>();
        Map<UUID, ByteArrayOutputStream> received = new ConcurrentHashMap<>();
        Map<UUID, List<byte[]>> hostControls = new ConcurrentHashMap<>();

        Transport host = openThroughRouter(HOST, HOST, true, 1, transports, log, new Transport.Listener() {
            @Override
            public void control(UUID from, byte[] payload) {
                hostControls.computeIfAbsent(from, k -> new CopyOnWriteArrayList<>()).add(payload);
            }

            @Override
            public void status(String message) {
                log.add("HOST: " + message);
            }
        });
        List<UUID> viewers = List.of(VIEWER_A, VIEWER_B, VIEWER_C);
        List<Transport> viewerTransports = new ArrayList<>();
        try {
            for (UUID v : viewers) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                received.put(v, buf);
                viewerTransports.add(openThroughRouter(v, HOST, false, 1, transports, log, new Transport.Listener() {
                    @Override
                    public void data(UUID from, byte[] payload) {
                        assertEquals(HOST, from);
                        synchronized (buf) {
                            buf.writeBytes(payload);
                        }
                    }

                    @Override
                    public void status(String message) {
                        log.add(v + ": " + message);
                    }
                }));
            }
            await(() -> host.connected().size() == 3
                    && viewerTransports.stream().allMatch(t -> t.connected().equals(List.of(HOST))), 20_000, log);
            await(() -> host.links().stream().allMatch(l -> l.open() && l.measured())
                    && viewerTransports.stream().allMatch(t -> t.budgetBps() > 0), 10_000, log);

            host.measure();
            await(() -> host.links().stream().allMatch(l -> l.rttNanos() > 0), 5_000, log);
            for (Transport.LinkInfo info : host.links()) {
                assertTrue(info.route().contains("host"), "expected direct host route, got " + info.route());
            }

            byte[] broadcast = new byte[32 * 1024];
            new Random(42).nextBytes(broadcast);
            assertTrue(host.send(broadcast));
            await(() -> viewers.stream().allMatch(v -> {
                ByteArrayOutputStream b = received.get(v);
                synchronized (b) { return b.size() == broadcast.length; }
            }), 10_000, log);
            for (UUID v : viewers) {
                synchronized (received.get(v)) {
                    assertArrayEquals(broadcast, received.get(v).toByteArray());
                    received.get(v).reset();
                }
            }

            byte[] onlyB = new byte[] {9, 8, 7, 6};
            assertTrue(host.send(VIEWER_B, onlyB));
            await(() -> {
                synchronized (received.get(VIEWER_B)) { return received.get(VIEWER_B).size() == onlyB.length; }
            }, 5_000, log);
            Thread.sleep(100);
            assertEquals(0, received.get(VIEWER_A).size());
            assertEquals(0, received.get(VIEWER_C).size());

            for (int i = 0; i < viewers.size(); i++) {
                assertTrue(viewerTransports.get(i).control(HOST, new byte[] {(byte) (i + 1), 0x55}));
            }
            await(() -> viewers.stream().allMatch(v -> hostControls.getOrDefault(v, List.of()).size() == 1), 5_000, log);

            synchronized (host) {
                host.links.get(VIEWER_B).rate.probed(250_000, 1_000_000_000L);
            }
            await(() -> host.budgetBps() == 1_600_000, 2_000, log);

            P2p.leave(VIEWER_B, 1);
            viewerTransports.get(1).close();
            assertTrue(viewerTransports.get(1).awaitClosed(5_000));
            await(() -> host.connected().size() == 2 && !host.connected().contains(VIEWER_B), 5_000, log);
            await(() -> host.budgetBps() > 10_000_000, 2_000, log);

            ByteArrayOutputStream bufB2 = new ByteArrayOutputStream();
            received.put(VIEWER_B, bufB2);
            Transport rejoinedB = openThroughRouter(VIEWER_B, HOST, false, 2, transports, log, new Transport.Listener() {
                @Override
                public void data(UUID from, byte[] payload) {
                    synchronized (bufB2) { bufB2.writeBytes(payload); }
                }

                @Override
                public void status(String message) {
                    log.add("B2: " + message);
                }
            });
            viewerTransports.set(1, rejoinedB);
            await(() -> host.connected().size() == 3 && rejoinedB.connected().equals(List.of(HOST)), 20_000, log);
            await(() -> host.links().stream().allMatch(l -> l.open() && l.measured()), 10_000, log);

            assertTrue(host.keyFrameWanted(), "rejoined viewer triggers keyFrameWanted");
            byte[] picture = Base64.getDecoder().decode("AAAAAWdCwB/ZCWwEQAAAAwBAAAAMg8YMkgAAAAFoy4PLIAAAAWWIhArxGKAAJAMcAAQ644AAl8SddeA=");
            Map<UUID, AtomicInteger> videoFrames = new ConcurrentHashMap<>();
            Map<UUID, AtomicInteger> audioLoud = new ConcurrentHashMap<>();
            byte[] tone = new byte[1920];
            for (int i = 0; i < 480; i++) {
                short s = (short) (Math.sin(i * 2 * Math.PI * 440 / 48_000) * 12_000);
                tone[i * 4] = tone[i * 4 + 2] = (byte) s;
                tone[i * 4 + 1] = tone[i * 4 + 3] = (byte) (s >> 8);
            }
            for (int i = 0; i < viewers.size(); i++) {
                UUID v = viewers.get(i);
                videoFrames.put(v, new AtomicInteger());
                audioLoud.put(v, new AtomicInteger());
                viewerTransports.get(i).watch(
                        frame -> { if (frame.buffer.getWidth() == 32) videoFrames.get(v).incrementAndGet(); },
                        (data, bits, rate, channels, frames) -> {
                            for (int j = 0; j + 1 < data.length; j += 2) {
                                if (Math.abs((short) (data[j] & 0xFF | data[j + 1] << 8)) > 1000) {
                                    audioLoud.get(v).incrementAndGet();
                                    break;
                                }
                            }
                        });
            }
            for (int tick = 0; tick < 300 && viewers.stream().anyMatch(v -> videoFrames.get(v).get() == 0 || audioLoud.get(v).get() == 0); tick++) {
                host.sound(tone);
                if (tick % 3 == 0) {
                    host.video(ByteBuffer.wrap(picture), tick * 900L, true, 32, 32);
                }
                Thread.sleep(10);
            }
            for (UUID v : viewers) {
                assertTrue(videoFrames.get(v).get() > 0, "viewer " + v + " received no video: " + log);
                assertTrue(audioLoud.get(v).get() > 0, "viewer " + v + " received no audio: " + log);
            }
        } finally {
            for (Transport t : viewerTransports) {
                t.close();
            }
            host.close();
            assertTrue(host.awaitClosed(5_000));
            for (Transport t : viewerTransports) {
                assertTrue(t.awaitClosed(5_000));
            }
        }
    }

    /** Real public Cloudflare STUN + unreachable STUN fallback test. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void connectsWithRealCloudflareStunAndWithUnreachableStunFallback() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        verifyPairConnectsWithStun(List.of(Protocol.DEFAULT_STUN_URL));
        verifyPairConnectsWithStun(List.of("stun:127.0.0.1:1"));
    }

    /** Duplicate ANSWER arriving before setRemoteDescription completes must NOT drop the viewer link. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void duplicateAnswerDoesNotDropLink() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> log = new CopyOnWriteArrayList<>();
        Transport[] peers = new Transport[2];
        peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), log::add,
                sig -> peers[1].signal(new Transport.Signal(sig.kind(), HOST, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        peers[1] = new Transport(new Protocol.Session(1, VIEWER_A, HOST, false, List.of()), log::add,
                sig -> {
                    Transport.Signal s = new Transport.Signal(sig.kind(), VIEWER_A, sig.data(), sig.sdpMid(), sig.sdpMlineIndex());
                    peers[0].signal(s);
                    if (sig.kind() == P2p.SignalKind.ANSWER) {
                        peers[0].signal(s);
                    }
                }, () -> {});
        try {
            peers[1].peers(List.of());
            peers[0].peers(List.of(VIEWER_A));
            await(() -> peers[0].connected().equals(List.of(VIEWER_A))
                    && peers[1].connected().equals(List.of(HOST)), 15_000, log);
            assertTrue(log.stream().noneMatch(s -> s.contains("Could not use")),
                    "duplicate answer should be ignored, not fail setRemoteDescription: " + log);
        } finally {
            peers[0].close();
            peers[1].close();
            assertTrue(peers[0].awaitClosed(5_000));
            assertTrue(peers[1].awaitClosed(5_000));
        }
    }

    /** Mutual hosting: A hosts room A & views B, while B hosts room B & views A simultaneously. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void mutualHostingCarriesTrafficInBothDirections() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        P2p.stunUrls = List::of;
        List<String> log = new CopyOnWriteArrayList<>();
        Map<String, Transport> map = new ConcurrentHashMap<>();
        ByteArrayOutputStream aFromB = new ByteArrayOutputStream();
        ByteArrayOutputStream bFromA = new ByteArrayOutputStream();

        P2p.Player pA = new P2p.Player(HOST, () -> false, payload -> routeMutual(HOST, payload, map));
        P2p.Player pB = new P2p.Player(VIEWER_A, () -> false, payload -> routeMutual(VIEWER_A, payload, map));

        Protocol.Session[] sessions = new Protocol.Session[4];
        P2p.request(capture(HOST, pA, s -> sessions[0] = s), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        P2p.request(capture(VIEWER_A, pB, s -> sessions[1] = s), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        P2p.request(capture(VIEWER_A, pB, s -> sessions[2] = s), new P2p.Request(P2p.Action.JOIN, 2, "A"), HOST);
        P2p.request(capture(HOST, pA, s -> sessions[3] = s), new P2p.Request(P2p.Action.JOIN, 2, "B"), VIEWER_A);

        Transport aHost = openMutual(sessions[0], map, log::add);
        Transport bHost = openMutual(sessions[1], map, log::add);
        Transport bViewA = openMutual(sessions[2], map, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { synchronized (bFromA) { bFromA.writeBytes(payload); } }
            @Override public void status(String m) { log.add(m); }
        });
        Transport aViewB = openMutual(sessions[3], map, new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { synchronized (aFromB) { aFromB.writeBytes(payload); } }
            @Override public void status(String m) { log.add(m); }
        });
        try {
            P2p.ready(HOST, new P2p.Ready(sessions[0].sessionId(), HOST));
            P2p.ready(VIEWER_A, new P2p.Ready(sessions[1].sessionId(), VIEWER_A));
            P2p.ready(VIEWER_A, new P2p.Ready(sessions[2].sessionId(), HOST));
            P2p.ready(HOST, new P2p.Ready(sessions[3].sessionId(), VIEWER_A));

            await(() -> aHost.connected().equals(List.of(VIEWER_A))
                    && bHost.connected().equals(List.of(HOST))
                    && bViewA.connected().equals(List.of(HOST))
                    && aViewB.connected().equals(List.of(VIEWER_A)), 20_000, log);
            await(() -> aHost.links().get(0).measured() && bHost.links().get(0).measured(), 10_000, log);

            byte[] msgAB = "hello from A to B".getBytes();
            byte[] msgBA = "hello from B to A".getBytes();
            assertTrue(aHost.send(msgAB));
            assertTrue(bHost.send(msgBA));
            await(() -> bFromA.size() == msgAB.length && aFromB.size() == msgBA.length, 5_000, log);
            assertArrayEquals(msgAB, bFromA.toByteArray());
            assertArrayEquals(msgBA, aFromB.toByteArray());

            P2p.leave(HOST, 2);
            aViewB.close();
            assertTrue(aViewB.awaitClosed(5_000));
            await(() -> bHost.connected().isEmpty(), 5_000, log);
            byte[] msgAB2 = "still alive".getBytes();
            assertTrue(aHost.send(msgAB2));
            await(() -> bFromA.size() == msgAB.length + msgAB2.length, 5_000, log);
        } finally {
            for (Transport t : List.of(aHost, bHost, bViewA, aViewB)) t.close();
            for (Transport t : List.of(aHost, bHost, bViewA, aViewB)) assertTrue(t.awaitClosed(5_000));
        }
    }

    private Transport[] openPair(List<String> log) throws Exception {
        Transport[] peers = new Transport[2];
        peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), log::add,
                sig -> peers[1].signal(new Transport.Signal(sig.kind(), HOST, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        peers[1] = new Transport(new Protocol.Session(1, VIEWER_A, HOST, false, List.of()), log::add,
                sig -> peers[0].signal(new Transport.Signal(sig.kind(), VIEWER_A, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        peers[1].peers(List.of());
        peers[0].peers(List.of(VIEWER_A));
        await(() -> peers[0].connected().equals(List.of(VIEWER_A)) && peers[1].connected().equals(List.of(HOST)), 20_000, log);
        return peers;
    }

    private void verifyPairConnectsWithStun(List<String> stuns) throws Exception {
        List<String> log = new CopyOnWriteArrayList<>();
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        Transport[] peers = new Transport[2];
        peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, stuns), log::add,
                sig -> peers[1].signal(new Transport.Signal(sig.kind(), HOST, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        peers[1] = new Transport(new Protocol.Session(1, VIEWER_A, HOST, false, stuns), new Transport.Listener() {
            @Override public void data(UUID from, byte[] payload) { synchronized (got) { got.writeBytes(payload); } }
            @Override public void status(String m) { log.add(m); }
        }, sig -> peers[0].signal(new Transport.Signal(sig.kind(), VIEWER_A, sig.data(), sig.sdpMid(), sig.sdpMlineIndex())), () -> {});
        try {
            peers[1].peers(List.of());
            peers[0].peers(List.of(VIEWER_A));
            await(() -> peers[0].connected().equals(List.of(VIEWER_A))
                    && peers[1].connected().equals(List.of(HOST)), 20_000, log);
            await(() -> peers[0].links().get(0).measured(), 10_000, log);
            byte[] msg = ("stun-test-" + stuns).getBytes();
            assertTrue(peers[0].send(msg));
            await(() -> { synchronized (got) { return got.size() == msg.length; } }, 5_000, log);
            assertArrayEquals(msg, got.toByteArray());
        } finally {
            peers[0].close();
            peers[1].close();
            assertTrue(peers[0].awaitClosed(5_000));
            assertTrue(peers[1].awaitClosed(5_000));
        }
    }

    @SuppressWarnings("unchecked")
    private static void seedSegments(DiscStream stream, byte[][] fakeSegments) throws Exception {
        var field = DiscStream.class.getDeclaredField("segments");
        field.setAccessible(true);
        var cachedCtor = Class.forName(DiscStream.class.getName() + "$Cached").getDeclaredConstructors()[0];
        cachedCtor.setAccessible(true);
        DiscSource.Quality lowQuality = new DiscSource.Quality(360, 24, 200);
        synchronized (stream) {
            Map<Integer, Object> map = (Map<Integer, Object>) field.get(stream);
            for (int i = 0; i < fakeSegments.length; i++) {
                map.put(i, cachedCtor.newInstance(lowQuality, CompletableFuture.completedFuture(fakeSegments[i]), (Runnable) () -> {}));
            }
        }
    }

    private static Transport openThroughRouter(UUID self, UUID hostId, boolean host, int reqId,
            Map<UUID, Transport> transports, List<String> log, Transport.Listener listener) {
        Protocol.Session[] assigned = new Protocol.Session[1];
        P2p.Player p = new P2p.Player(self, () -> false, payload -> {
            if (payload instanceof P2p.Session s) {
                assigned[0] = s.session();
            } else {
                Transport t = transports.get(self);
                if (t == null) return;
                if (payload instanceof P2p.Peers peers) t.peers(peers.viewers());
                else if (payload instanceof P2p.ServerSignal sig)
                    t.signal(new Transport.Signal(sig.kind(), sig.from(), sig.data(), sig.sdpMid(), sig.sdpMlineIndex()));
                else if (payload instanceof P2p.Closed c) t.closed(c.reason());
            }
        });
        P2p.request(p, new P2p.Request(host ? P2p.Action.HOST : P2p.Action.JOIN, reqId, host ? "" : "Host"), host ? null : hostId);
        assertNotNull(assigned[0], "expected session assignment for " + self);
        long sid = assigned[0].sessionId();
        Transport transport = Transport.open(assigned[0], listener, sig ->
                P2p.signal(self, new P2p.ClientSignal(sid, hostId, sig.peer(), sig.kind(), sig.data(), sig.sdpMid(), sig.sdpMlineIndex())));
        transports.put(self, transport);
        P2p.ready(self, new P2p.Ready(sid, hostId));
        return transport;
    }

    private static P2p.Player capture(UUID id, P2p.Player delegate, java.util.function.Consumer<Protocol.Session> onSession) {
        return new P2p.Player(id, () -> false, payload -> {
            if (payload instanceof P2p.Session s) onSession.accept(s.session());
            else delegate.send().accept(payload);
        });
    }

    private static void routeMutual(UUID self, CustomPacketPayload payload, Map<String, Transport> map) {
        if (payload instanceof P2p.Peers p) {
            Transport t = map.get(self + ":" + p.hostId());
            if (t != null) t.peers(p.viewers());
        } else if (payload instanceof P2p.ServerSignal s) {
            Transport t = map.get(self + ":" + s.hostId());
            if (t != null) t.signal(new Transport.Signal(s.kind(), s.from(), s.data(), s.sdpMid(), s.sdpMlineIndex()));
        } else if (payload instanceof P2p.Closed c) {
            Transport t = map.get(self + ":" + c.hostId());
            if (t != null) t.closed(c.reason());
        }
    }

    private static Transport openMutual(Protocol.Session session, Map<String, Transport> map, Transport.Listener listener) {
        Transport t = Transport.open(session, listener, sig ->
                P2p.signal(session.peerId(), new P2p.ClientSignal(session.sessionId(), session.hostId(),
                        sig.peer(), sig.kind(), sig.data(), sig.sdpMid(), sig.sdpMlineIndex())));
        map.put(session.peerId() + ":" + session.hostId(), t);
        return t;
    }

    private static <T> T roundTrip(net.minecraft.network.codec.StreamCodec<ByteBuf, T> codec, T value) {
        ByteBuf buf = Unpooled.buffer();
        codec.encode(buf, value);
        T decoded = codec.decode(buf);
        assertEquals(0, buf.readableBytes(), "codec must consume all bytes");
        return decoded;
    }

    private static P2p.Player player(UUID id, List<CustomPacketPayload> sent) {
        return new P2p.Player(id, () -> false, sent::add);
    }

    private static void await(BooleanSupplier condition, long millis, Object... context) throws InterruptedException {
        long end = System.currentTimeMillis() + millis;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, () -> "timed out " + Arrays.toString(context));
            Thread.sleep(20);
        }
    }
}
