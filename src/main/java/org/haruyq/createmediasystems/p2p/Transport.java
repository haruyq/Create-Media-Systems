package org.haruyq.createmediasystems.p2p;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.haruyq.createmediasystems.Downloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.onvoid.webrtc.CreateSessionDescriptionObserver;
import dev.onvoid.webrtc.PeerConnectionFactory;
import dev.onvoid.webrtc.PeerConnectionObserver;
import dev.onvoid.webrtc.RTCAnswerOptions;
import dev.onvoid.webrtc.RTCCandidatePairChangeEvent;
import dev.onvoid.webrtc.RTCConfiguration;
import dev.onvoid.webrtc.RTCDataChannel;
import dev.onvoid.webrtc.RTCDataChannelBuffer;
import dev.onvoid.webrtc.RTCDataChannelInit;
import dev.onvoid.webrtc.RTCDataChannelObserver;
import dev.onvoid.webrtc.RTCDataChannelState;
import dev.onvoid.webrtc.RTCEncodedVideoFrameInjector;
import dev.onvoid.webrtc.RTCEncodedVideoFrameInjectorObserver;
import dev.onvoid.webrtc.RTCIceCandidate;
import dev.onvoid.webrtc.RTCIceServer;
import dev.onvoid.webrtc.RTCOfferOptions;
import dev.onvoid.webrtc.RTCPeerConnection;
import dev.onvoid.webrtc.RTCPeerConnectionState;
import dev.onvoid.webrtc.RTCRtpCodecCapability;
import dev.onvoid.webrtc.RTCRtpTransceiver;
import dev.onvoid.webrtc.RTCRtpTransceiverDirection;
import dev.onvoid.webrtc.RTCRtpTransceiverInit;
import dev.onvoid.webrtc.RTCSdpType;
import dev.onvoid.webrtc.RTCSessionDescription;
import dev.onvoid.webrtc.SetSessionDescriptionObserver;
import dev.onvoid.webrtc.media.MediaStreamTrack;
import dev.onvoid.webrtc.media.MediaType;
import dev.onvoid.webrtc.media.audio.AudioTrack;
import dev.onvoid.webrtc.media.audio.AudioTrackSink;
import dev.onvoid.webrtc.media.audio.CustomAudioSource;
import dev.onvoid.webrtc.media.audio.HeadlessAudioDeviceModule;
import dev.onvoid.webrtc.media.video.VideoTrack;
import dev.onvoid.webrtc.media.video.VideoTrackSink;

/**
 * A client's direct P2P session (see P2p): signals over NeoForge packets through the Minecraft server, then holds a
 * WebRTC DataChannel to each viewer (as host) or to the host (as viewer), over direct ICE candidates only: no TURN, no
 * relay. The host measures each viewer's connection as it opens, by sending as much as it takes for a moment (see
 * LinkRate), then sends payloads to each paced at what it measured. Client only: it loads native WebRTC.
 * <p>
 * Everything runs on the session's own thread; native callbacks only hand work to it, and nothing runs once the
 * session is closed. Listener calls come on that thread too, never the game's.
 */
public final class Transport implements AutoCloseable {
    /** Largest payload {@link #send} takes. */
    public static final int MAX_PAYLOAD = 64 * 1024;
    /** Most bytes waiting for one peer, here and in WebRTC's own buffer each. */
    static final int MAX_QUEUED = 1 << 20;
    /** Most received bytes waiting for the listener, each frame counted {@link #FRAME_COST} more. */
    static final long MAX_INBOUND = 4L << 20;
    static final int FRAME_COST = 256;
    private static final int MAX_PENDING = 64;
    private static final long CONNECT_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30);
    /** Overridden in tests for fast timeout verification. */
    static volatile long connectTimeoutNanos = CONNECT_TIMEOUT_NANOS;
    private static final Set<Transport> LIVE = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean SHUTDOWN_HOOK = new AtomicBoolean();
    private static final long TICK_MILLIS = 10;
    private static final byte DATA = 0, PING = 1, PONG = 2, CONTROL = 3, PROBE = 4, PROBE_REPORT = 5;
    /** How long the host sends a new viewer probe frames, and in what size, keeping at most this much in flight. */
    private static final long PROBE_NANOS = 1_000_000_000L;
    private static final int PROBE_FRAME = 16 * 1024;
    private static final int PROBE_BUFFER = 512 * 1024;
    private static final Pattern CANDIDATE_TYPE = Pattern.compile(" typ (\\S+)");
    /** Used only to download webrtc-java natives from Maven Central. */
    private static final HttpClient DOWNLOAD_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();
    /** webrtc-java's version, as gradle.properties' webrtc_version (P2pTest checks the jar's own). */
    static final String WEBRTC_VERSION = "1.0.0";
    /** The SHA-256 of each of its native jars on Maven Central (as published beside them), by platform. */
    private static final Map<String, String> NATIVES = Map.of(
            "windows-x86_64", "52861d929f7e3a597c8a8b9649baf2f861422aa3b4638592ff87db45c202eff9",
            "windows-aarch64", "03409015e7cfe6920315ccf65c3daa80b893f4bcadc1c1a5e38939ddafd93422",
            "linux-x86_64", "bcb5111397dd72cc257a2587dbc82cf330e7d11810d51947a16f61deeed52d0f",
            "linux-aarch64", "63dafd0694d376af88a1bb2811c7370e8c32e1189fb8196a445a17e46fb7dcb7",
            "linux-aarch32", "054e5bce4c051a2b14189b56430214fd19b97fb9451e5a13b474fc1a75e87adb",
            "macos-x86_64", "254e8363e370d89ec7d8a56d11c9cd1eec957bfe7e9356d4365346c3868aa601",
            "macos-aarch64", "bfe8a806603bd6cf7e547c728b7885b7c189c16c02b0e73011f0e3548afddc91");
    private static final Logger LOGGER = LoggerFactory.getLogger(Transport.class);

    public enum State {
        CONNECTING, CONNECTED, CLOSED
    }

    public interface Listener {
        default void control(UUID from, byte[] payload) {}
        /** {@code payload} (the receiver's own copy) from the host. */
        default void data(UUID from, byte[] payload) {
        }

        /** Something worth telling the player: a peer connected or failed, a ping's time, the session closing. */
        void status(String message);
    }

    /** One typed WebRTC signaling message (outbound: {@code peer} is destination; inbound: {@code peer} is sender). */
    public record Signal(P2p.SignalKind kind, UUID peer, String data, String sdpMid, int sdpMlineIndex) {
    }

    private final Protocol.Session session;
    private final Listener listener;
    private final Consumer<Signal> signal;
    private final Runnable onClose;
    private final ScheduledExecutorService thread;
    private final long startedAt = System.nanoTime();
    private final CountDownLatch finished = new CountDownLatch(1);
    final AtomicLong inbound = new AtomicLong();
    final Map<UUID, Link> links = new LinkedHashMap<>();
    /** Viewers the host has tried, so one whose connection failed isn't tried again until it rejoins. */
    private final Set<UUID> tried = new HashSet<>();
    /** Channels WebRTC handed over that this session's thread has yet to take or release. */
    private final Set<RTCDataChannel> handed = ConcurrentHashMap.newKeySet();
    private PeerConnectionFactory factory;
    private HeadlessAudioDeviceModule audio;
    private volatile State state = State.CONNECTING;
    private volatile long budgetBps;
    private volatile long received;
    private volatile long backlog;
    /**
     * A screen share's sound (host): one track every viewer's sender plays, each encoding it for itself. Its video is
     * encoded once, elsewhere, and injected into each (see {@link #video}).
     */
    private CustomAudioSource screenSound;
    private AudioTrack screenSoundTrack;
    /** A viewer joined or lost a picture, so the screen share's next frame must be a key frame (see #keyFrameWanted). */
    private final AtomicBoolean keyFrame = new AtomicBoolean();
    /** What watches the host's screen share here (viewer): its pictures and its sound, as they are decoded. */
    private final Set<VideoTrackSink> pictures = ConcurrentHashMap.newKeySet();
    private final Set<AudioTrackSink> sounds = ConcurrentHashMap.newKeySet();

    /**
     * A session signaling with {@code signal} and running {@code onClose} once it closes, however early.
     */
    Transport(Protocol.Session session, Listener listener, Consumer<Signal> signal, Runnable onClose) {
        this.session = session;
        this.listener = listener;
        this.signal = signal;
        this.onClose = onClose;
        this.thread = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("CMS P2P").factory());
        LIVE.add(this);
        if (SHUTDOWN_HOOK.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().name("CMS P2P shutdown").unstarted(Transport::shutDownAll));
        }
        post(() -> {
            audio = new HeadlessAudioDeviceModule();
            factory = new PeerConnectionFactory(audio);
        });
        thread.scheduleAtFixedRate(() -> run(this::tick), TICK_MILLIS, TICK_MILLIS, TimeUnit.MILLISECONDS);
    }

    /**
     * Opens a session using NeoForge packet signaling via {@code signal}. Natives must be loaded ({@link #loadNatives}).
     */
    public static Transport open(Protocol.Session session, Listener listener, Consumer<Signal> signal) {
        return new Transport(session, listener, signal, () -> { });
    }

    /**
     * Downloads webrtc-java's native library for this computer from Maven Central into {@code dir} (unless it already
     * is there) for webrtc-java to load from, or into another folder if this Java can't pass {@code dir}'s path to
     * Windows (see {@link #loadable}). Call before the first session, off the game thread; never on a dedicated server.
     */
    public static synchronized void loadNatives(Path dir) throws IOException {
        String platform = platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        if (platform == null) {
            throw new IOException("Direct P2P has no native WebRTC for " + System.getProperty("os.name") + " on "
                    + System.getProperty("os.arch"));
        }
        String library = System.mapLibraryName("webrtc-java-" + platform);
        Charset ansi;
        try {
            ansi = Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8"));
        } catch (RuntimeException unknown) {
            ansi = StandardCharsets.US_ASCII;
        }
        List<Path> fallbacks = new ArrayList<>();
        for (String variable : List.of("LOCALAPPDATA", "ProgramData")) {
            String base = System.getenv(variable);
            if (base != null && !base.isBlank()) {
                fallbacks.add(Path.of(base, "create_media_systems", "webrtc"));
            }
        }
        fallbacks.add(Path.of(System.getProperty("java.io.tmpdir"), "create_media_systems", "webrtc"));
        IOException failed = null;
        byte[] jar = null;
        for (Path base : loadable(dir, ansi, fallbacks)) {
            Path target = base.resolve(WEBRTC_VERSION);
            try {
                if (!Files.isRegularFile(target.resolve(library))) {
                    if (jar == null) {
                        jar = download(platform);
                    }
                    unpack(jar, target, library);
                }
            } catch (IOException e) {
                failed = e;
                continue;
            }
            // webrtc-java's NativeLoader.LIBRARY_DIR_PROPERTY: loads it there, in place.
            System.setProperty("webrtc.java.library.dir", target.toAbsolutePath().toString());
            return;
        }
        throw failed != null ? failed : new IOException("This Java can't pass any folder's path to Windows for native WebRTC: "
                + "rename the game folder in Latin letters, or set Windows' system locale (language for non-Unicode programs) to match it");
    }

    /**
     * Of {@code preferred} and then {@code fallbacks}, those whose path this Java can pass to Windows. HotSpot hands
     * Windows a library's path in the system's code page ({@code ansi}, sun.jnu.encoding), so a folder named in a
     * script that code page lacks turns to "?" and the library fails to load ("Can't find dependent libraries"):
     * an instance folder named in Japanese, on a PC whose system locale is English.
     */
    static List<Path> loadable(Path preferred, Charset ansi, List<Path> fallbacks) {
        CharsetEncoder encoder = ansi.newEncoder();
        List<Path> loadable = new ArrayList<>();
        for (Path path : java.util.stream.Stream.concat(java.util.stream.Stream.of(preferred), fallbacks.stream()).toList()) {
            if (encoder.canEncode(path.toAbsolutePath().toString())) {
                loadable.add(path);
            }
        }
        return loadable;
    }

    /**
     * webrtc-java's name for this computer's native build ({@code windows-x86_64} and so on), as its jars on Maven
     * Central are classified; null where it has none.
     */
    @org.jetbrains.annotations.Nullable
    static String platform(String osName, String osArch) {
        String os = osName.toLowerCase(Locale.ROOT), arch = osArch.toLowerCase(Locale.ROOT);
        String family = os.startsWith("windows") ? "windows" : os.startsWith("mac") ? "macos" : os.startsWith("linux") ? "linux" : null;
        String bits = switch (arch) {
            case "amd64", "x86_64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            case "arm", "aarch32" -> "aarch32";
            default -> null;
        };
        String platform = family == null || bits == null ? null : family + "-" + bits;
        return platform != null && NATIVES.containsKey(platform) ? platform : null;
    }

    /** webrtc-java's jar of natives for {@code platform}, checked against the SHA-256 pinned in {@link #NATIVES}. */
    private static byte[] download(String platform) throws IOException {
        URI uri = URI.create("https://repo1.maven.org/maven2/dev/onvoid/webrtc/webrtc-java/" + WEBRTC_VERSION
                + "/webrtc-java-" + WEBRTC_VERSION + "-" + platform + ".jar");
        LOGGER.info("Downloading native WebRTC from {}", uri);
        var jar = new java.io.ByteArrayOutputStream();
        Downloads.verified(DOWNLOAD_HTTP, uri, jar, NATIVES.get(platform), 128 * 1024 * 1024, Duration.ofMinutes(30), "Native WebRTC", null);
        return jar.toByteArray();
    }

    /** The library and its licenses (META-INF/LICENSE, NOTICE, licenses/) out of {@code jar}, into {@code target}. */
    private static void unpack(byte[] jar, Path target, String library) throws IOException {
        Files.createDirectories(target);
        Path partial = Files.createTempFile(target, library, ".part");
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            boolean found = false;
            for (java.util.zip.ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                if (name.equals(library)) {
                    Files.copy(zip, partial, StandardCopyOption.REPLACE_EXISTING);
                    found = true;
                } else if (name.equals("META-INF/LICENSE") || name.equals("META-INF/NOTICE") || name.startsWith("META-INF/licenses/")) {
                    Path license = target.resolve(name.substring("META-INF/".length())).normalize();
                    if (license.startsWith(target)) {
                        Files.createDirectories(license.getParent());
                        Files.copy(zip, license, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            if (!found) {
                throw new IOException("The native WebRTC download has no " + library);
            }
            // The library last, so one that is there was unpacked whole.
            Files.move(partial, target.resolve(library), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    public State state() {
        return state;
    }

    public boolean host() {
        return session.host();
    }

    public UUID hostId() {
        return session.hostId();
    }

    /**
     * In bit/s: as host, the slowest connected viewer's pace (see LinkRate), 0 while none is connected; as viewer,
     * what the host's probe measured coming in, 0 until it has.
     */
    public long budgetBps() {
        return budgetBps;
    }

    /**
     * Most bytes waiting for one connected viewer, in its queue here and in WebRTC's buffer, as of the last 10 ms;
     * 0 if none. It grows while payloads come faster than the budget or the network lets them out.
     */
    public long backlog() {
        return backlog;
    }

    public long received() {
        return received;
    }

    /**
     * One connection as of now, for the debug overlay: its ICE route, the last round trip measured on it (0 before
     * any), its pace (host) or what the probe measured (viewer), whether that probe has answered, the bytes waiting
     * to go out, and since when it is open.
     */
    public record LinkInfo(UUID peer, boolean open, String route, long rttNanos, long bps, boolean measured, long backlog,
                           long openedAt) {
    }

    public synchronized List<LinkInfo> links() {
        return links.values().stream().map(l -> new LinkInfo(l.peer, l.open, l.route, l.rttNanos,
                session.host() ? l.rate.bps() : budgetBps, session.host() ? l.rate.measured() : l.probeEnded, l.backlog,
                l.openedAt)).toList();
    }

    public synchronized List<UUID> connected() {
        return links.values().stream().filter(l -> l.open).map(l -> l.peer).toList();
    }

    /**
     * Queues a copy of {@code payload} (at most {@link #MAX_PAYLOAD} bytes) for every connected viewer, sent as the
     * budget allows. False, and queued for none, if this isn't the host, no viewer is connected or one has a full
     * queue: try again later.
     */
    public synchronized boolean send(byte[] payload) {
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("Payload over " + MAX_PAYLOAD + " bytes");
        }
        List<Link> open = links.values().stream().filter(l -> l.open).toList();
        if (state == State.CLOSED || !session.host() || open.isEmpty()
                || open.stream().anyMatch(l -> l.queued + payload.length + 1 > MAX_QUEUED)) {
            return false;
        }
        byte[] frame = frame(DATA, payload);
        for (Link link : open) {
            link.queue.add(frame);
            link.queued += frame.length;
        }
        return true;
    }

    public synchronized boolean send(UUID peer, byte[] payload) {
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("Payload too large");
        }
        return session.host() && queue(peer, DATA, payload);
    }

    public synchronized boolean control(UUID peer, byte[] payload) {
        if (payload.length > 256) {
            throw new IllegalArgumentException("Control message too large");
        }
        return queue(peer, CONTROL, payload);
    }

    /**
     * Hands every connected viewer one H.264 frame of the host's screen share, encoded once for all of them (see
     * ScreenShare): {@code rtp} is its RTP time (90 kHz). A viewer takes frames from its first key frame on.
     */
    public synchronized void video(ByteBuffer frame, long rtp, boolean key, int width, int height) {
        if (state == State.CLOSED || !session.host()) {
            return;
        }
        for (Link link : links.values()) {
            if (link.open && link.injector != null) {
                link.injector.injectFrame(frame.duplicate(), rtp, key, width, height);
            }
        }
    }

    /** Whether a viewer has asked for a key frame of the screen share since this was last asked (host). */
    public boolean keyFrameWanted() {
        return keyFrame.getAndSet(false);
    }

    /** Hands every viewer 10 ms of the screen share's sound: 480 frames of 16-bit 48 kHz stereo (host). */
    public synchronized void sound(byte[] chunk) {
        if (state != State.CLOSED && screenSound != null && chunk != null && chunk.length >= 1920) {
            screenSound.pushAudio(chunk, 16, 48_000, 2, 480);
        }
    }

    /**
     * {@code picture} and {@code sound} are given the host's screen share as it is decoded here (viewer), on WebRTC's
     * threads; null leaves either out. Frames are only valid during the call.
     */
    public void watch(VideoTrackSink picture, AudioTrackSink sound) {
        if (picture != null) {
            pictures.add(picture);
        }
        if (sound != null) {
            sounds.add(sound);
        }
    }

    public void unwatch(VideoTrackSink picture, AudioTrackSink sound) {
        if (picture != null) {
            pictures.remove(picture);
        }
        if (sound != null) {
            sounds.remove(sound);
        }
    }

    /** A browser's ask for stereo Opus, which WebRTC otherwise sends as mono; both sides' descriptions carry it. */
    static String stereo(String sdp) {
        return sdp.contains("stereo=1") ? sdp : sdp.replace("useinbandfec=1", "useinbandfec=1;stereo=1;sprop-stereo=1");
    }

    private boolean queue(UUID peer, byte type, byte[] payload) {
        Link link = links.get(peer);
        if (state == State.CLOSED || link == null || !link.open || link.queued + payload.length + 1 > MAX_QUEUED) {
            return false;
        }
        byte[] frame = frame(type, payload);
        link.queue.add(frame);
        link.queued += frame.length;
        return true;
    }

    /** Pings every connected peer over its DataChannel; each answer is reported with its time. */
    public void ping() {
        post(() -> {
            if (links.values().stream().noneMatch(l -> l.open)) {
                listener.status("No peer is connected directly yet.");
            }
            ping(false);
        });
    }

    /** Pings every connected peer without reporting: the answers only update {@link LinkInfo#rttNanos}. */
    public void measure() {
        post(() -> ping(true));
    }

    /** A quiet ping carries a ninth byte, which the peer echoes back with the rest. */
    private void ping(boolean quiet) {
        for (Link link : links.values()) {
            if (link.open && link.channel.getBufferedAmount() < MAX_QUEUED) {
                ByteBuffer body = ByteBuffer.allocate(quiet ? 9 : 8).putLong(System.nanoTime());
                link.sendNow(frame(PING, body.array()));
            }
        }
    }

    @Override
    public void close() {
        post(() -> shutDown(null));
    }

    void closed(String reason) {
        post(() -> shutDown(reason == null || reason.isBlank() ? "The session closed." : "The session closed: " + reason));
    }

    void peers(List<UUID> viewers) {
        post(() -> {
            state = State.CONNECTED;
            if (session.host()) {
                Set<UUID> current = new HashSet<>(viewers);
                current.remove(session.peerId());
                for (UUID gone : List.copyOf(links.keySet())) {
                    if (!current.contains(gone)) {
                        drop(links.get(gone), null);
                    }
                }
                tried.retainAll(current);
                for (UUID viewer : current) {
                    if (tried.add(viewer)) {
                        offer(viewer);
                    }
                }
            }
        });
    }

    void signal(Signal message) {
        post(() -> handle(message));
    }

    private void handle(Signal message) {
        switch (message.kind()) {
            case OFFER -> {
                UUID from = message.peer();
                if (session.host() || !from.equals(session.hostId()) || !Protocol.isValidSdp(message.data())) {
                    return;
                }
                Link old = links.remove(from);
                if (old != null) {
                    old.close();
                }
                Link link = new Link(from);
                link.describe(new RTCSessionDescription(RTCSdpType.OFFER, message.data()), () ->
                        link.pc.createAnswer(new RTCAnswerOptions(), link.created(P2p.SignalKind.ANSWER)));
            }
            case ANSWER -> {
                Link link = links.get(message.peer());
                if (!session.host() || link == null || link.remoteSet || link.remoteSetting
                        || !Protocol.isValidSdp(message.data())) {
                    return;
                }
                link.describe(new RTCSessionDescription(RTCSdpType.ANSWER, message.data()), () -> { });
            }
            case ICE -> {
                Link link = links.get(message.peer());
                String candidate = message.data();
                if (link == null || !Protocol.isDirectCandidate(candidate)
                        || !Protocol.isValidSdpMid(message.sdpMid())
                        || !Protocol.isValidMlineIndex(message.sdpMlineIndex())) {
                    return;
                }
                RTCIceCandidate ice = new RTCIceCandidate(message.sdpMid(), message.sdpMlineIndex(), candidate);
                if (link.remoteSet) {
                    link.pc.addIceCandidate(ice);
                } else if (link.pending.size() < MAX_PENDING) {
                    link.pending.add(ice);
                }
            }
        }
    }

    /** Whether {@code candidate} is a direct one (host, server or peer reflexive), never a relay. */
    static boolean direct(String candidate) {
        return Protocol.isDirectCandidate(candidate);
    }

    private void offer(UUID viewer) {
        Link link = new Link(viewer);
        RTCDataChannelInit init = new RTCDataChannelInit();
        link.attach(link.pc.createDataChannel("cms", init));
        link.screen();
        link.pc.createOffer(new RTCOfferOptions(), link.created(P2p.SignalKind.OFFER));
    }

    /**
     * The bytes {@code peer} acknowledged, {@code nanos} after they were queued for it: how its pace follows the
     * connection (see LinkRate). Host only; deliveries that began before its probe answered say nothing.
     */
    public void delivered(UUID peer, long bytes, long nanos) {
        post(() -> {
            Link link = links.get(peer);
            if (session.host() && link != null && link.open && link.rate.measured()
                    && System.nanoTime() - nanos - link.probedAt >= 0) {
                link.rate.delivered(bytes, nanos);
            }
        });
    }

    private void tick() {
        long now = System.nanoTime();
        if (!session.host() && links.isEmpty()) {
            if (now - startedAt > connectTimeoutNanos) {
                shutDown("Could not connect directly to " + name(session.hostId()) + " in "
                        + Math.max(1, TimeUnit.NANOSECONDS.toSeconds(connectTimeoutNanos))
                        + " s. The host did not answer.");
            }
            return;
        }
        long most = 0;
        long slowest = 0;
        for (Link link : List.copyOf(links.values())) {
            if (!link.open) {
                if (now - link.createdAt > connectTimeoutNanos) {
                    drop(link, "Could not connect directly to " + name(link.peer) + " in "
                            + Math.max(1, TimeUnit.NANOSECONDS.toSeconds(connectTimeoutNanos)) + " s. Both of you may be "
                            + "behind strict NATs or firewalls: try the same LAN, allowing UDP or forwarding a port.");
                }
                continue;
            }
            if (session.host() && !probe(link, now)) {
                continue;
            }
            slowest = slowest == 0 ? link.rate.bps() : Math.min(slowest, link.rate.bps());
            double rate = link.rate.bps() / 8.0;
            link.tokens = Math.min(Math.max(MAX_PAYLOAD + 1, rate * 0.05),
                    link.tokens + rate * (now - link.lastTick) / 1e9);
            link.lastTick = now;
            while (!link.queue.isEmpty() && link.queue.peek().length <= link.tokens
                    && link.channel.getBufferedAmount() < MAX_QUEUED) {
                byte[] frame = link.queue.poll();
                link.queued -= frame.length;
                link.tokens -= frame.length;
                if (!link.sendNow(frame)) {
                    break;
                }
            }
            if (!link.closed) {
                link.backlog = link.queued + link.channel.getBufferedAmount();
                most = Math.max(most, link.backlog);
            }
        }
        backlog = most;
        if (session.host()) {
            budgetBps = slowest;
        }
    }

    private boolean probe(Link link, long now) {
        if (link.probeEnded) {
            return true;
        }
        if (now - link.openedAt < PROBE_NANOS) {
            byte[] frame = new byte[PROBE_FRAME + 1];
            frame[0] = PROBE;
            // At most the bound a tick, under the session's lock: a channel that drains as fast as it is filled
            // (in-process, with a screen share's sound beside it) would otherwise never let go.
            for (int sent = 0; sent < PROBE_BUFFER && link.channel.getBufferedAmount() < PROBE_BUFFER && link.sendNow(frame);
                    sent += frame.length) {
                // Filled up to the bound, or dropped.
            }
            return false;
        }
        link.probeEnded = link.sendNow(new byte[] {PROBE, 1});
        return false;
    }

    private static byte[] frame(byte type, byte[] body) {
        byte[] frame = new byte[body.length + 1];
        frame[0] = type;
        System.arraycopy(body, 0, frame, 1, body.length);
        return frame;
    }

    private void receive(Link link, byte[] frame) {
        if (frame.length == 0) {
            return;
        }
        switch (frame[0]) {
            case CONTROL -> {
                if (frame.length <= 257) {
                    listener.control(link.peer, java.util.Arrays.copyOfRange(frame, 1, frame.length));
                }
            }
            case DATA -> {
                if (!session.host() && link.peer.equals(session.hostId())) {
                    byte[] payload = new byte[frame.length - 1];
                    System.arraycopy(frame, 1, payload, 0, payload.length);
                    received += payload.length;
                    listener.data(link.peer, payload);
                }
            }
            case PROBE -> {
                if (!session.host() && link.peer.equals(session.hostId()) && !link.probeEnded) {
                    probed(link, frame);
                }
            }
            case PROBE_REPORT -> {
                if (session.host() && link.probeEnded && !link.rate.measured() && frame.length == 17) {
                    ByteBuffer report = ByteBuffer.wrap(frame, 1, 16);
                    link.rate.probed(report.getLong(), report.getLong());
                    link.probedAt = System.nanoTime();
                    LOGGER.info(String.format(Locale.ROOT, "Measured the direct connection to %s: %.1f Mbps",
                            name(link.peer), link.rate.bps() / 1e6));
                }
            }
            case PING -> {
                if (link.channel.getBufferedAmount() < MAX_QUEUED) {
                    frame[0] = PONG;
                    link.sendNow(frame);
                }
            }
            case PONG -> {
                long rtt = frame.length == 9 || frame.length == 10 ? System.nanoTime() - ByteBuffer.wrap(frame, 1, 8).getLong() : -1;
                // A round trip under a minute; the peer echoes the time it was sent, so anything else is not one.
                if (rtt >= 0 && rtt < 60_000_000_000L) {
                    link.rttNanos = rtt;
                    if (frame.length == 9) {
                        listener.status(String.format(Locale.ROOT, "%s: %.1f ms over a direct %s connection", name(link.peer),
                                rtt / 1e6, link.route));
                    }
                }
            }
            default -> { }
        }
    }

    /**
     * A viewer counts the host's probe as it comes: bytes after the first frame, over the time from it to the last.
     * At the end it reports them, and keeps the rate as its own measure (see {@link #budgetBps}).
     */
    private void probed(Link link, byte[] frame) {
        long now = System.nanoTime();
        if (frame.length > 2) {
            if (!link.probeStarted) {
                link.probeStarted = true;
                link.probeFirst = now;
            } else {
                link.probeBytes += frame.length;
            }
            link.probeLast = now;
            return;
        }
        link.probeEnded = true;
        long nanos = link.probeLast - link.probeFirst;
        link.sendNow(frame(PROBE_REPORT, ByteBuffer.allocate(16).putLong(link.probeBytes).putLong(nanos).array()));
        LinkRate rate = new LinkRate();
        rate.probed(link.probeBytes, nanos);
        budgetBps = rate.bps();
        LOGGER.info(String.format(Locale.ROOT, "Measured the direct connection from the host: %.1f Mbps", budgetBps / 1e6));
    }

    /** Closes {@code link}, telling the player {@code reason} if any. A viewer has nothing left without its host. */
    private void drop(Link link, String reason) {
        if (link == null || link.closed) {
            return;
        }
        link.close();
        links.remove(link.peer, link);
        if (!session.host()) {
            shutDown(reason != null ? reason : "Lost the direct connection to the host.");
        } else if (reason != null) {
            listener.status(reason);
        }
    }

    private void shutDown(String reason) {
        if (state == State.CLOSED) {
            return;
        }
        state = State.CLOSED;
        backlog = 0;
        try {
            for (Link link : List.copyOf(links.values())) {
                link.close();
            }
            links.clear();
            // Every connection is closed, so WebRTC hands over no more: release what is left while the factory lives.
            for (RTCDataChannel channel : handed) {
                release(channel::close);
                release(channel::dispose);
            }
            handed.clear();
            if (screenSoundTrack != null) {
                release(screenSoundTrack::dispose);
                release(screenSound::dispose);
            }
            pictures.clear();
            sounds.clear();
            if (factory != null) {
                release(factory::dispose);
            }
            if (audio != null) {
                release(audio::dispose);
            }
        } finally {
            thread.shutdown();
            LIVE.remove(this);
            finished.countDown();
            onClose.run();
        }
        listener.status(reason != null ? reason : "Left the P2P session.");
    }

    /** Waits up to {@code millis} for native WebRTC teardown in {@link #shutDown} to finish. */
    boolean awaitClosed(long millis) throws InterruptedException {
        return finished.await(millis, TimeUnit.MILLISECONDS);
    }

    /** Disposes every live native WebRTC factory before JVM exit so Windows DllMain never deadlocks on live threads. */
    private static void shutDownAll() {
        List<Transport> active = List.copyOf(LIVE);
        active.forEach(Transport::close);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        for (Transport transport : active) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            try {
                transport.finished.await(remaining, TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static void release(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            LOGGER.warn("Could not release native WebRTC", e);
        }
    }

    /** Runs {@code task} on the session's thread, unless the session is closed. */
    private void post(Runnable task) {
        post(task, () -> { });
    }

    /** {@link #post(Runnable)}, then {@code after} either way, once: on the session's thread or, if closed, here. */
    private void post(Runnable task, Runnable after) {
        try {
            thread.execute(() -> {
                try {
                    run(task);
                } finally {
                    after.run();
                }
            });
        } catch (RejectedExecutionException e) {
            after.run();
        }
    }

    private synchronized void run(Runnable task) {
        if (state != State.CLOSED) {
            try {
                task.run();
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("Direct P2P failed", e);
                shutDown("Direct P2P failed: " + Protocol.reason(e));
            }
        }
    }

    private void send(Signal message) {
        signal.accept(message);
    }

    private String name(UUID peer) {
        return peer.equals(session.hostId()) ? "the host" : "viewer " + peer;
    }

    final class Link {
        final UUID peer;
        final RTCPeerConnection pc;
        final long createdAt = System.nanoTime();
        final List<RTCIceCandidate> pending = new ArrayList<>();
        /** This side's candidates, held until its offer or answer is signalled, which they must not overtake. */
        final List<Signal> held = new ArrayList<>();
        final ArrayDeque<byte[]> queue = new ArrayDeque<>();
        RTCDataChannel channel;
        boolean remoteSetting, remoteSet, signalled, open, closed;
        /** Set on WebRTC's thread once this peer sent too much: nothing more of it is taken. */
        volatile boolean rejected;
        int queued;
        double tokens;
        long lastTick = createdAt;
        final LinkRate rate = new LinkRate();
        /** When it opened and when its probe answered (host); the probe as it comes in (viewer). */
        long openedAt, probedAt, probeFirst, probeLast, probeBytes;
        /** The last round trip measured, and the bytes waiting for it as of the last tick (see LinkInfo). */
        long rttNanos, backlog;
        boolean probeStarted, probeEnded;
        String route = "direct";
        /** The screen share's senders to this viewer (host), and what puts its encoded video on one, once open. */
        RTCRtpTransceiver video;
        RTCEncodedVideoFrameInjector injector;

        Link(UUID peer) {
            this.peer = peer;
            RTCConfiguration config = new RTCConfiguration();
            for (String url : session.stunUrls()) {
                RTCIceServer server = new RTCIceServer();
                server.urls.add(url);
                config.iceServers.add(server);
            }
            config.portAllocatorConfig.setDisableRelay(true);
            pc = factory.createPeerConnection(config, new PeerConnectionObserver() {
                @Override
                public void onIceCandidate(RTCIceCandidate candidate) {
                    later(() -> {
                        if (Protocol.isDirectCandidate(candidate.sdp)
                                && Protocol.isValidSdpMid(candidate.sdpMid)
                                && Protocol.isValidMlineIndex(candidate.sdpMLineIndex)) {
                            Signal ice = new Signal(P2p.SignalKind.ICE, peer, candidate.sdp,
                                    candidate.sdpMid, candidate.sdpMLineIndex);
                            if (signalled) {
                                send(ice);
                            } else if (held.size() < MAX_PENDING) {
                                held.add(ice);
                            }
                        }
                    });
                }

                @Override
                public void onConnectionChange(RTCPeerConnectionState change) {
                    later(() -> {
                        if (change == RTCPeerConnectionState.FAILED) {
                            drop(Link.this, "The direct connection to " + name(peer) + " failed: no direct route "
                                    + "between you (strict NAT or firewall). Try the same LAN, allowing UDP or forwarding a port.");
                        } else if (change == RTCPeerConnectionState.CLOSED) {
                            drop(Link.this, null);
                        }
                    });
                }

                @Override
                public void onSelectedCandidatePairChanged(RTCCandidatePairChangeEvent event) {
                    String local = event.getLocal().sdp, remote = event.getRemote().sdp;
                    later(() -> {
                        if (!direct(local) || !direct(remote)) {
                            drop(Link.this, "Refused a relayed route to " + name(peer) + ".");
                        } else {
                            route = type(local) + "/" + type(remote);
                        }
                    });
                }

                /** The host's screen share (viewer): handed on to what watches it, from WebRTC's threads. */
                @Override
                public void onTrack(RTCRtpTransceiver transceiver) {
                    if (session.host()) {
                        return;
                    }
                    MediaStreamTrack track = transceiver.getReceiver().getTrack();
                    if (track instanceof VideoTrack video) {
                        // The sink owns each frame WebRTC hands it, a native copy (w*h*1.5 bytes) that GC never
                        // frees; what watches only reads it during the call (see VideoFrame#put).
                        video.addSink(frame -> {
                            try {
                                pictures.forEach(sink -> sink.onVideoFrame(frame));
                            } finally {
                                frame.release();
                            }
                        });
                    } else if (track instanceof AudioTrack sound) {
                        sound.addSink((data, bits, rate, channels, frames) ->
                                sounds.forEach(sink -> sink.onData(data, bits, rate, channels, frames)));
                    }
                }

                @Override
                public void onDataChannel(RTCDataChannel dataChannel) {
                    // Held until taken here, or released by shutDown should the session close first.
                    handed.add(dataChannel);
                    post(() -> {
                        handed.remove(dataChannel);
                        if (closed || session.host() || channel != null) {
                            release(dataChannel::close);
                            release(dataChannel::dispose);
                        } else {
                            attach(dataChannel);
                            opened();
                        }
                    });
                }
            });
            if (pc == null) {
                throw new IllegalStateException("WebRTC could not create a peer connection");
            }
            links.put(peer, this);
        }

        void attach(RTCDataChannel dataChannel) {
            channel = dataChannel;
            channel.registerObserver(new RTCDataChannelObserver() {
                @Override
                public void onBufferedAmountChange(long sentDataSize) {
                }

                @Override
                public void onStateChange() {
                    later(Link.this::opened);
                }

                @Override
                public void onMessage(RTCDataChannelBuffer buffer) {
                    take(buffer.data);
                }
            });
        }

        /**
         * Copies a received frame (WebRTC frees it once this returns) for the session's thread, within the inbound
         * bound. A frame too large, or one more than the listener keeps up with, drops the peer, once.
         */
        void take(ByteBuffer data) {
            if (rejected || state == State.CLOSED) {
                return;
            }
            int size = data.remaining();
            int cost = size + FRAME_COST;
            boolean fits = size <= MAX_PAYLOAD + 1;
            if (fits && inbound.addAndGet(cost) > MAX_INBOUND) {
                inbound.addAndGet(-cost);
                fits = false;
            }
            if (!fits) {
                rejected = true;
                later(() -> drop(this, "Dropped " + name(peer) + ": it sent more than this client keeps up with."));
                return;
            }
            byte[] frame = new byte[size];
            data.get(frame);
            post(() -> {
                if (!closed) {
                    receive(this, frame);
                }
            }, () -> inbound.addAndGet(-cost));
        }

        /**
         * Host: a screen share's video (H.264, which encodes in software far faster than WebRTC's default VP8) and
         * sound, send only, offered to every viewer whether or not anything is shared yet, so a share starting later
         * needs no new offer. The sound plays from the session's one track; the video is injected (see #video).
         */
        void screen() {
            RTCRtpTransceiverInit init = new RTCRtpTransceiverInit();
            init.direction = RTCRtpTransceiverDirection.SEND_ONLY;
            // Streams of their own, which WebRTC does not hold in step: the host delays the video itself (see ScreenShare).
            init.streamIds = List.of("screen-video");
            video = pc.addTransceiver(MediaType.VIDEO, init);
            List<RTCRtpCodecCapability> h264 = factory.getRtpSenderCapabilities(MediaType.VIDEO).getCodecs().stream()
                    .filter(c -> c.getMimeType().equalsIgnoreCase("video/H264")
                            || c.getMimeType().toLowerCase(Locale.ROOT).endsWith("/rtx")).toList();
            if (!h264.isEmpty()) {
                video.setCodecPreferences(h264);
            }
            RTCRtpTransceiverInit soundInit = new RTCRtpTransceiverInit();
            soundInit.direction = RTCRtpTransceiverDirection.SEND_ONLY;
            soundInit.streamIds = List.of("screen-sound");
            RTCRtpTransceiver sound = pc.addTransceiver(MediaType.AUDIO, soundInit);
            if (screenSound == null) {
                screenSound = new CustomAudioSource();
                screenSoundTrack = factory.createAudioTrack("screen-sound", screenSound);
            }
            sound.getSender().replaceTrack(screenSoundTrack);
        }

        /** Follows the channel's state; a viewer's may be open already when it is handed over. */
        void opened() {
            RTCDataChannelState now = channel.getState();
            if (now == RTCDataChannelState.OPEN && !open) {
                open = true;
                openedAt = System.nanoTime();
                if (video != null) {
                    injector = video.getSender().createEncodedVideoFrameInjector(new RTCEncodedVideoFrameInjectorObserver() {
                        @Override
                        public void onKeyFrameRequest() {
                            keyFrame.set(true);
                        }

                        @Override
                        public void onBitrateChange(int allocated, int available) {
                        }
                    });
                    keyFrame.set(true);
                }
                LOGGER.info("Connected directly to {}.", name(peer));
            } else if (now == RTCDataChannelState.CLOSED) {
                drop(this, "The connection to " + name(peer) + " closed.");
            }
        }

        /** Hands {@code task} to the session's thread, to run only if this link is still current there. */
        void later(Runnable task) {
            post(() -> {
                if (!closed) {
                    task.run();
                }
            });
        }

        void describe(RTCSessionDescription description, Runnable then) {
            remoteSetting = true;
            pc.setRemoteDescription(description, new SetSessionDescriptionObserver() {
                @Override
                public void onSuccess() {
                    later(() -> {
                        remoteSet = true;
                        pending.forEach(pc::addIceCandidate);
                        pending.clear();
                        then.run();
                    });
                }

                @Override
                public void onFailure(String error) {
                    later(() -> drop(Link.this, "Could not use " + name(peer) + "'s session description."));
                }
            });
        }

        CreateSessionDescriptionObserver created(P2p.SignalKind kind) {
            return new CreateSessionDescriptionObserver() {
                @Override
                public void onSuccess(RTCSessionDescription created) {
                    RTCSessionDescription description = new RTCSessionDescription(created.sdpType, stereo(created.sdp));
                    later(() -> pc.setLocalDescription(description, new SetSessionDescriptionObserver() {
                        @Override
                        public void onSuccess() {
                            later(() -> {
                                if (!Protocol.isValidSdp(description.sdp)) {
                                    drop(Link.this, "The session description came out too large or invalid.");
                                    return;
                                }
                                send(new Signal(kind, peer, description.sdp, "", 0));
                                signalled = true;
                                held.forEach(Transport.this::send);
                                held.clear();
                            });
                        }

                        @Override
                        public void onFailure(String error) {
                            later(() -> drop(Link.this, "Could not set up the connection to " + name(peer) + "."));
                        }
                    }));
                }

                @Override
                public void onFailure(String error) {
                    later(() -> drop(Link.this, "Could not set up the connection to " + name(peer) + "."));
                }
            };
        }

        /** Hands {@code frame} to WebRTC now; false (and the link dropped) if it can't take it. */
        boolean sendNow(byte[] frame) {
            try {
                channel.send(new RTCDataChannelBuffer(ByteBuffer.wrap(frame), true));
                return true;
            } catch (Exception e) {
                drop(this, "Could not send to " + name(peer) + ".");
                return false;
            }
        }

        void close() {
            closed = true;
            open = false;
            queue.clear();
            queued = 0;
            if (injector != null) {
                // Under the session's lock, as video() is: no frame is being injected into it.
                release(injector::dispose);
                injector = null;
            }
            if (channel != null) {
                release(channel::unregisterObserver);
                release(channel::close);
                release(channel::dispose);
                channel = null;
            }
            release(pc::close);
        }
    }

    private static String type(String candidate) {
        Matcher type = CANDIDATE_TYPE.matcher(candidate);
        return type.find() ? type.group(1) : "?";
    }
}
