package org.haruyq.createmediasystems.p2p;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Direct P2P's session metadata and signaling validation rules (see P2p). */
public final class Protocol {
    /** Default public STUN server used when the server config does not override it. */
    public static final String DEFAULT_STUN_URL = "stun:stun.cloudflare.com:3478";
    /** Most a connection is taken to carry, in bit/s: 100 Gbps. */
    public static final long MAX_BPS = 100_000_000_000L;
    /** Bounds on STUN lists and WebRTC signaling payloads. */
    public static final int MAX_STUN_URLS = 16, MAX_STUN_URL = 256;
    public static final int MAX_SDP = 48 * 1024, MAX_CANDIDATE = 2048, MAX_SDP_MID = 64, MAX_MLINE_INDEX = 1024;
    private static final Set<String> DIRECT_TYPES = Set.of("host", "srflx", "prflx");

    private Protocol() {
    }

    /** Whether {@code url} is a syntactically safe {@code stun:} URL (never TURN). */
    public static boolean isValidStunUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        if (trimmed.length() <= 5 || trimmed.length() > MAX_STUN_URL
                || !trimmed.toLowerCase(Locale.ROOT).startsWith("stun:")) {
            return false;
        }
        String rest = trimmed.substring(5);
        if (rest.isEmpty() || rest.startsWith("/")) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c >= 0x7f) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code candidate} is a direct ICE candidate (host, srflx or prflx), never a relay. */
    public static boolean isDirectCandidate(String candidate) {
        if (candidate == null || candidate.length() > MAX_CANDIDATE
                || !candidate.startsWith("candidate:") || !isPrintable(candidate)) {
            return false;
        }
        String[] parts = candidate.split("\\s+");
        return parts.length >= 8 && "typ".equals(parts[6]) && DIRECT_TYPES.contains(parts[7]);
    }

    /** Whether {@code sdp} is a bounded ASCII SDP containing only direct ICE candidates (if any). */
    public static boolean isValidSdp(String sdp) {
        if (sdp == null || sdp.length() > MAX_SDP || !sdp.startsWith("v=0")) {
            return false;
        }
        for (int i = 0; i < sdp.length(); i++) {
            if (sdp.charAt(i) >= 0x80) {
                return false;
            }
        }
        for (String line : sdp.split("\\R")) {
            if (line.startsWith("a=candidate:") && !isDirectCandidate(line.substring(2))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isValidSdpMid(String mid) {
        return mid != null && mid.length() <= MAX_SDP_MID && isPrintable(mid);
    }

    public static boolean isValidMlineIndex(int index) {
        return index >= 0 && index < MAX_MLINE_INDEX;
    }

    /** A readable cause for {@code error}; never null. */
    public static String reason(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    private static boolean isPrintable(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return false;
            }
        }
        return true;
    }

    /** A peer's session assignment from the Minecraft server. */
    public record Session(long sessionId, UUID peerId, UUID hostId, boolean host, List<String> stunUrls) {
        public Session {
            if (sessionId <= 0 || peerId == null || hostId == null || stunUrls == null
                    || stunUrls.size() > MAX_STUN_URLS
                    || stunUrls.stream().anyMatch(u -> !isValidStunUrl(u))) {
                throw new IllegalArgumentException("Not a valid P2P session");
            }
            stunUrls = List.copyOf(stunUrls);
        }

        @Override
        public String toString() {
            return "Session[" + (host ? "host" : "viewer") + ", id=" + sessionId + "]";
        }
    }
}
