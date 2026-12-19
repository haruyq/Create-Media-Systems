package org.haruyq.createmediasystems.p2p;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Two real native WebRTC peers in this process, signalling through NeoForge-style typed callbacks (and through
 * {@link P2p}'s own server router): checks the probe each connection is measured with, the bytes that cross their
 * DataChannel, pacing and backpressure, screen share tracks, and closing.
 * Natives ship for 64-bit Windows only in local CI checks, so the tests that load them run only there.
 */
class TransportTest {
    static final UUID HOST = P2pTest.HOST;
    static final UUID VIEWER = P2pTest.VIEWER;

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void sendsBytesDirectlyAtTheBudgetAndCloses() throws Exception {
        // Not a temporary directory: Windows can't delete a loaded library.
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> said = new CopyOnWriteArrayList<>();
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        Transport[] peers = new Transport[2];
        Transport host = peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), said::add,
                sig -> forward(sig, HOST, peers[1]), () -> { });
        Transport viewer = peers[1] = new Transport(new Protocol.Session(1, VIEWER, HOST, false, List.of()), new Transport.Listener() {
            @Override
            public void data(UUID from, byte[] payload) {
                assertEquals(HOST, from);
                synchronized (got) {
                    got.writeBytes(payload);
                }
            }

            @Override
            public void status(String message) {
                said.add(message);
            }
        }, sig -> forward(sig, VIEWER, peers[0]), () -> { });
        try {
            assertFalse(host.send(new byte[1]), "no viewer yet");
            viewer.peers(List.of());
            host.peers(List.of(VIEWER));
            await(() -> host.connected().equals(List.of(VIEWER)) && viewer.connected().equals(List.of(HOST)), 20_000, said);
            assertFalse(viewer.send(new byte[1]), "only the host sends");
            await(() -> host.budgetBps() != LinkRate.INITIAL_BPS && viewer.budgetBps() > 0, 10_000, said);
            // In-process, the probe measures far more than real connections carry: pace this one at 8 Mbit/s.
            synchronized (host) {
                host.links.get(VIEWER).rate.probed(1_250_000, 1_000_000_000L);
            }
            await(() -> host.budgetBps() == 8_000_000, 1_000, said);
            assertEquals(0, viewer.received(), "the probe is not data");

            byte[] data = new byte[2 << 20];
            new Random(1).nextBytes(data);
            long start = System.nanoTime();
            boolean refused = false;
            long backlog = 0;
            for (int at = 0; at < data.length; ) {
                backlog = Math.max(backlog, host.backlog());
                int n = Math.min(Transport.MAX_PAYLOAD, data.length - at);
                byte[] chunk = java.util.Arrays.copyOfRange(data, at, at + n);
                if (host.send(chunk)) {
                    at += n;
                } else {
                    refused = true;
                    Thread.sleep(5);
                }
            }
            await(() -> {
                synchronized (got) {
                    return got.size() == data.length;
                }
            }, 20_000);
            double seconds = (System.nanoTime() - start) / 1e9;
            synchronized (got) {
                assertArrayEquals(data, got.toByteArray());
            }
            assertTrue(refused, "a full queue pushes back");
            assertTrue(backlog > Transport.MAX_QUEUED / 2, "a full queue shows as backlog, saw " + backlog);
            await(() -> host.backlog() == 0, 5_000);
            // 16 Mbit at 8 Mbit/s, less the first burst.
            assertTrue(seconds > 1.6, "paced at the budget, took " + seconds + " s");

            host.ping();
            await(() -> said.stream().anyMatch(s -> s.contains("ms over a direct")), 5_000);
        } finally {
            host.close();
            viewer.close();
        }
        await(() -> host.state() == Transport.State.CLOSED && viewer.state() == Transport.State.CLOSED, 5_000);
        long received = viewer.received();
        assertFalse(host.send(new byte[1]));
        assertEquals(0, host.backlog());
        viewer.peers(List.of());
        Thread.sleep(200);
        assertEquals(received, viewer.received());
        assertEquals(Transport.State.CLOSED, viewer.state(), "nothing reopens a closed session");
    }

    /** End-to-end through P2p's own NeoForge signaling router with zero external API. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void connectsEndToEndThroughNeoForgeRouter() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        P2p.stunUrls = List::of;
        P2p.start();
        List<String> said = new CopyOnWriteArrayList<>();
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        Transport[] transports = new Transport[2];
        P2p.Player hostPlayer = new P2p.Player(HOST, () -> false, payload -> {
            if (payload instanceof P2p.Peers p && transports[0] != null) transports[0].peers(p.viewers());
            else if (payload instanceof P2p.ServerSignal s && transports[0] != null)
                transports[0].signal(new Transport.Signal(s.kind(), s.from(), s.data(), s.sdpMid(), s.sdpMlineIndex()));
            else if (payload instanceof P2p.Closed c && transports[0] != null) transports[0].closed(c.reason());
        });
        P2p.Player viewerPlayer = new P2p.Player(VIEWER, () -> false, payload -> {
            if (payload instanceof P2p.Peers p && transports[1] != null) transports[1].peers(p.viewers());
            else if (payload instanceof P2p.ServerSignal s && transports[1] != null)
                transports[1].signal(new Transport.Signal(s.kind(), s.from(), s.data(), s.sdpMid(), s.sdpMlineIndex()));
            else if (payload instanceof P2p.Closed c && transports[1] != null) transports[1].closed(c.reason());
        });
        Protocol.Session[] assigned = new Protocol.Session[2];
        P2p.request(new P2p.Player(HOST, () -> false, p -> {
            if (p instanceof P2p.Session s) assigned[0] = s.session();
            else hostPlayer.send().accept(p);
        }), new P2p.Request(P2p.Action.HOST, 1, ""), null);
        P2p.request(new P2p.Player(VIEWER, () -> false, p -> {
            if (p instanceof P2p.Session s) assigned[1] = s.session();
            else viewerPlayer.send().accept(p);
        }), new P2p.Request(P2p.Action.JOIN, 1, "Host"), HOST);
        long sid = assigned[0].sessionId();
        transports[0] = Transport.open(assigned[0], said::add, sig ->
                P2p.signal(HOST, new P2p.ClientSignal(sid, HOST, sig.peer(), sig.kind(), sig.data(), sig.sdpMid(), sig.sdpMlineIndex())));
        transports[1] = Transport.open(assigned[1], new Transport.Listener() {
            @Override
            public void data(UUID from, byte[] payload) {
                synchronized (got) {
                    got.writeBytes(payload);
                }
            }

            @Override
            public void status(String message) {
                said.add(message);
            }
        }, sig -> P2p.signal(VIEWER, new P2p.ClientSignal(sid, HOST, sig.peer(), sig.kind(), sig.data(), sig.sdpMid(), sig.sdpMlineIndex())));
        try {
            P2p.ready(HOST, new P2p.Ready(sid, HOST));
            P2p.ready(VIEWER, new P2p.Ready(sid, HOST));
            await(() -> transports[0].connected().equals(List.of(VIEWER))
                    && transports[1].connected().equals(List.of(HOST)), 20_000, said);
            byte[] payload = new byte[] {1, 2, 3, 4, 5};
            assertTrue(transports[0].send(payload));
            await(() -> {
                synchronized (got) {
                    return got.size() == payload.length;
                }
            }, 10_000, said);
            synchronized (got) {
                assertArrayEquals(payload, got.toByteArray());
            }
            P2p.leave(HOST, 1);
            await(() -> transports[1].state() == Transport.State.CLOSED, 5_000, said);
        } finally {
            transports[0].close();
            transports[1].close();
            P2p.stop();
            P2p.start();
            P2p.stunUrls = P2pFeature::stunUrls;
        }
    }

    /** The host's screen share: its encoded pictures and its stereo sound reach what watches it on the viewer. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void carriesTheScreenShareToTheViewer() throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        List<String> said = new CopyOnWriteArrayList<>();
        Transport[] peers = new Transport[2];
        Transport host = peers[0] = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), said::add,
                sig -> forward(sig, HOST, peers[1]), () -> { });
        Transport viewer = peers[1] = new Transport(new Protocol.Session(1, VIEWER, HOST, false, List.of()), said::add,
                sig -> forward(sig, VIEWER, peers[0]), () -> { });
        // One 32x32 red H264 key frame, constrained baseline, as FFmpeg's libx264 encodes it.
        byte[] picture = Base64.getDecoder().decode("AAAAAWdCwB/ZCWwEQAAAAwBAAAAMg8YMkgAAAAFoy4PLIAAAAWWIhArxGKAAJAMcAAQ644AAl8SddeA=");
        List<Integer> widths = new CopyOnWriteArrayList<>();
        int[] channels = new int[1];
        long[] loud = new long[1];
        dev.onvoid.webrtc.media.video.VideoTrackSink pictures = frame -> widths.add(frame.buffer.getWidth());
        dev.onvoid.webrtc.media.audio.AudioTrackSink sound = (data, bits, rate, count, frames) -> {
            channels[0] = count;
            for (int i = 0; i + 1 < data.length; i += 2) {
                if (Math.abs((short) (data[i] & 0xFF | data[i + 1] << 8)) > 1000) {
                    loud[0]++;
                }
            }
        };
        try {
            viewer.watch(pictures, sound);
            viewer.peers(List.of());
            host.peers(List.of(VIEWER));
            await(() -> host.connected().equals(List.of(VIEWER)) && viewer.connected().equals(List.of(HOST)), 20_000, said);
            assertTrue(host.keyFrameWanted(), "a new viewer asks for a key frame");
            byte[] tone = new byte[1920];
            for (int i = 0; i < 480; i++) {
                short s = (short) (Math.sin(i * 2 * Math.PI * 440 / 48_000) * 12_000);
                for (int c = 0; c < 2; c++) {
                    tone[i * 4 + c * 2] = (byte) s;
                    tone[i * 4 + c * 2 + 1] = (byte) (s >> 8);
                }
            }
            for (int tick = 0; tick < 300 && (widths.isEmpty() || loud[0] == 0); tick++) {
                host.sound(tone);
                if (tick % 3 == 0) {
                    host.video(ByteBuffer.wrap(picture), tick * 900L, true, 32, 32);
                }
                Thread.sleep(10);
            }
            assertFalse(widths.isEmpty(), "no picture reached the viewer " + said);
            assertEquals(32, widths.getFirst());
            assertTrue(loud[0] > 0, "no sound reached the viewer " + said);
            assertEquals(2, channels[0], "the sound stays stereo");
        } finally {
            viewer.unwatch(pictures, sound);
            host.close();
            viewer.close();
        }
    }

    /** A peer that sends a frame too large, or more than a busy listener keeps up with, is dropped once and holds nothing. */
    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void dropsAPeerThatSendsTooMuchOnce() throws Exception {
        UUID other = new UUID(0, 3);
        Semaphore busy = new Semaphore(0);
        List<String> said = new CopyOnWriteArrayList<>();
        Map<UUID, Transport.Link> links = new HashMap<>();
        Transport host = busyHost(busy, said, links, VIEWER, other);
        try {
            Transport.Link a = links.get(VIEWER), b = links.get(other);
            int cost = Transport.MAX_PAYLOAD + 1 + Transport.FRAME_COST;
            a.take(ByteBuffer.allocate(Transport.MAX_PAYLOAD + 1));
            a.take(ByteBuffer.allocate(Transport.MAX_PAYLOAD + 2));
            assertEquals(cost, host.inbound.get(), "a frame too large reserves nothing");
            a.take(ByteBuffer.allocate(1));
            assertEquals(cost, host.inbound.get(), "nor does anything after it");
            for (int i = 0; i < 100; i++) {
                b.take(ByteBuffer.allocate(Transport.MAX_PAYLOAD + 1));
            }
            assertEquals(Transport.MAX_INBOUND / cost * cost, host.inbound.get(), "up to the bound, no further");
            busy.release();
            await(() -> host.inbound.get() == 0, 5_000, said);
            await(() -> said.stream().filter(s -> s.contains("sent more than")).count() == 2, 5_000, said);
            synchronized (host) {
                assertTrue(host.links.isEmpty());
            }
        } finally {
            busy.release();
            host.close();
        }
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    void releasesWhatClosingLeavesUndelivered() throws Exception {
        Semaphore busy = new Semaphore(0);
        List<String> said = new CopyOnWriteArrayList<>();
        Map<UUID, Transport.Link> links = new HashMap<>();
        Transport host = busyHost(busy, said, links, VIEWER);
        try {
            Transport.Link link = links.get(VIEWER);
            host.close();
            // Comes in after the close, still queued behind the listener.
            link.take(ByteBuffer.allocate(1));
            assertEquals(1 + Transport.FRAME_COST, host.inbound.get());
            busy.release();
            await(() -> host.state() == Transport.State.CLOSED && host.inbound.get() == 0, 5_000, said);
            link.take(ByteBuffer.allocate(1));
            assertEquals(0, host.inbound.get(), "nothing is taken once closed");
        } finally {
            busy.release();
            host.close();
        }
    }

    private static Transport busyHost(Semaphore busy, List<String> said, Map<UUID, Transport.Link> links, UUID... viewers)
            throws Exception {
        Transport.loadNatives(Path.of("build", "p2p-test-natives"));
        Transport host = new Transport(new Protocol.Session(1, HOST, HOST, true, List.of()), message -> {
            said.add(message);
            if (message.startsWith("No peer")) {
                try {
                    busy.tryAcquire(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }, sig -> { }, () -> { });
        host.peers(List.of(viewers));
        await(() -> {
            synchronized (host) {
                return host.links.size() == viewers.length;
            }
        }, 5_000, said);
        synchronized (host) {
            links.putAll(host.links);
        }
        host.ping();
        await(() -> said.contains("No peer is connected directly yet."), 5_000, said);
        return host;
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, architectures = {"amd64", "x86_64"})
    @EnabledIfEnvironmentVariable(named = "CMS_P2P_UNSPELLABLE_DIR", matches = ".+")
    void loadsNativesAskedForInAFolderThisJavaCannotSpell() throws Exception {
        Path asked = Path.of(System.getenv("CMS_P2P_UNSPELLABLE_DIR"), "한글");
        assertFalse(java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding")).newEncoder()
                .canEncode(asked.toAbsolutePath().toString()), "needs a system code page without Hangul");
        Transport.loadNatives(asked);
        String used = System.getProperty("webrtc.java.library.dir");
        assertTrue(used.startsWith(System.getenv("LOCALAPPDATA")), used);
        new dev.onvoid.webrtc.PeerConnectionFactory().dispose();
    }

    private static void forward(Transport.Signal signal, UUID from, Transport to) {
        assertEquals(from.equals(HOST) ? VIEWER : HOST, signal.peer());
        to.signal(new Transport.Signal(signal.kind(), from, signal.data(), signal.sdpMid(), signal.sdpMlineIndex()));
    }

    private static void await(BooleanSupplier condition, long millis, Object... context) throws InterruptedException {
        long end = System.currentTimeMillis() + millis;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, () -> "timed out " + java.util.Arrays.toString(context));
            Thread.sleep(20);
        }
    }
}
