package org.haruyq.createmediasystems.p2p;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

class P2pTest {
    static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID VIEWER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void validatesStunUrlsAndRefusesTurnOrMalformedOnes() {
        assertTrue(Protocol.isValidStunUrl(Protocol.DEFAULT_STUN_URL));
        assertTrue(Protocol.isValidStunUrl("stun:stun.example.com:3478"));
        assertTrue(Protocol.isValidStunUrl("STUN:stun.l.google.com:19302"));
        assertFalse(Protocol.isValidStunUrl("turn:relay.example.com:3478"));
        assertFalse(Protocol.isValidStunUrl("turns:relay.example.com:5349"));
        assertFalse(Protocol.isValidStunUrl("stun:"));
        assertFalse(Protocol.isValidStunUrl("stun:host with spaces:3478"));
        assertFalse(Protocol.isValidStunUrl("http://stun.example.com:3478"));
        assertFalse(Protocol.isValidStunUrl(null));
        assertThrows(IllegalArgumentException.class,
                () -> new Protocol.Session(1, VIEWER, HOST, false, List.of("turn:relay.example.com")));
        assertThrows(IllegalArgumentException.class,
                () -> new Protocol.Session(0, VIEWER, HOST, false, List.of()));
    }

    @Test
    void encodesAndDecodesSessionPayload() {
        Protocol.Session session = new Protocol.Session(42, VIEWER, HOST, false, List.of(Protocol.DEFAULT_STUN_URL));
        P2p.Session sent = new P2p.Session(session, 7);
        ByteBuf buffer = Unpooled.buffer();
        P2p.Session.CODEC.encode(buffer, sent);
        FriendlyByteBuf expected = new FriendlyByteBuf(Unpooled.buffer());
        expected.writeVarLong(42).writeUUID(VIEWER).writeUUID(HOST).writeBoolean(false)
                .writeVarInt(1).writeUtf(Protocol.DEFAULT_STUN_URL).writeVarInt(7);
        assertArrayEquals(ByteBufUtil.getBytes(expected), ByteBufUtil.getBytes(buffer));
        assertEquals(sent, P2p.Session.CODEC.decode(buffer));
    }

    @Test
    void encodesAndDecodesSignalingPayloads() {
        P2p.ClientSignal c2s = new P2p.ClientSignal(9, HOST, VIEWER, P2p.SignalKind.ICE,
                "candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0", "0", 1);
        ByteBuf buf = Unpooled.buffer();
        P2p.ClientSignal.CODEC.encode(buf, c2s);
        assertEquals(c2s, P2p.ClientSignal.CODEC.decode(buf));

        P2p.ServerSignal s2c = new P2p.ServerSignal(9, HOST, HOST, P2p.SignalKind.OFFER, "v=0\r\n", "", 0);
        ByteBuf buf2 = Unpooled.buffer();
        P2p.ServerSignal.CODEC.encode(buf2, s2c);
        assertEquals(s2c, P2p.ServerSignal.CODEC.decode(buf2));
    }

    @Test
    void acceptsDirectCandidatesAndValidSdpsOnly() {
        assertTrue(Transport.direct("candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0"));
        assertTrue(Transport.direct("candidate:2 1 udp 1686052607 203.0.113.5 54321 typ srflx raddr 192.168.1.2 rport 54321"));
        assertFalse(Transport.direct("candidate:3 1 udp 41885439 198.51.100.7 3478 typ relay raddr 203.0.113.5 rport 54321"));
        assertFalse(Transport.direct("candidate:4 1 udp 1 1.2.3.4 1"));
        assertTrue(Protocol.isValidSdp("v=0\r\na=candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host\r\n"));
        assertFalse(Protocol.isValidSdp("v=0\r\na=candidate:3 1 udp 41885439 198.51.100.7 3478 typ relay raddr 1.2.3.4 rport 1\r\n"));
        assertFalse(Protocol.isValidSdp("not-an-sdp"));
    }

    @Test
    void unpacksNativesWhereWindowsCanBeToldThePath() {
        java.nio.file.Path japanese = java.nio.file.Path.of("C:/Users/fujit/AppData/Roaming/SBModUpdater/instances/SB発症盲目サーバー/create_media_systems/webrtc");
        java.nio.file.Path local = java.nio.file.Path.of("C:/Users/fujit/AppData/Local/create_media_systems/webrtc");
        java.nio.file.Path temp = java.nio.file.Path.of("C:/Users/fujit/AppData/Local/Temp/create_media_systems/webrtc");
        assertEquals(java.util.List.of(local, temp), Transport.loadable(japanese, java.nio.charset.Charset.forName("windows-1252"),
                java.util.List.of(local, temp)), "an English system locale can't spell the instance folder");
        assertEquals(java.util.List.of(japanese, local), Transport.loadable(japanese, java.nio.charset.Charset.forName("MS932"),
                java.util.List.of(local)), "a Japanese one can, and it comes first");
        assertEquals(java.util.List.of(), Transport.loadable(japanese, java.nio.charset.StandardCharsets.US_ASCII,
                java.util.List.of(java.nio.file.Path.of("C:/Users/藤井/AppData/Local"))));
    }

    @Test
    void namesWebrtcJavasNativeBuildForEachComputer() {
        assertEquals("windows-x86_64", Transport.platform("Windows 11", "amd64"));
        assertEquals("windows-aarch64", Transport.platform("Windows 11", "aarch64"));
        assertEquals("macos-aarch64", Transport.platform("Mac OS X", "aarch64"));
        assertEquals("macos-x86_64", Transport.platform("Mac OS X", "x86_64"));
        assertEquals("linux-x86_64", Transport.platform("Linux", "amd64"));
        assertEquals("linux-aarch32", Transport.platform("Linux", "arm"));
        assertEquals(null, Transport.platform("Windows 10", "x86"));
        assertEquals(null, Transport.platform("FreeBSD", "amd64"));
    }

    @Test
    void downloadsTheWebrtcNativesOfTheVersionItIsBuiltWith() throws Exception {
        java.util.Properties pom = new java.util.Properties();
        try (var in = dev.onvoid.webrtc.PeerConnectionFactory.class.getResourceAsStream(
                "/META-INF/maven/dev.onvoid.webrtc/webrtc-java/pom.properties")) {
            pom.load(in);
        }
        assertEquals(pom.getProperty("version"), Transport.WEBRTC_VERSION,
                "update Transport.WEBRTC_VERSION and its SHA-256s with webrtc_version");
    }
}
