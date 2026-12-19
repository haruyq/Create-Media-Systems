package org.haruyq.createmediasystems.playback;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.haruyq.createmediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Client-side CCTV live broadcast resolver (ported from CMS-API's providers.py). Resolves CCTV/CGTN live channels
 * directly from this client without an external API server.
 */
final class CctvLiveResolver {
    private static final Pattern HOST = Pattern.compile("(?:[a-z0-9-]+\\.)*(?:cctv\\.com|cntv\\.cn|cntv\\.com)");
    private static final Pattern PATH = Pattern.compile("/live/(cctv(?:[1-9]|1[0-7])(?:plus|[a-z])?|cgtn(?:[a-z]*)?)/?");
    private static final Pattern HTML5_DATA = Pattern.compile("\\bhtml5VideoData\\s*=\\s*'");
    private static final Pattern DRM_QUERY = Pattern.compile("(?:drm=1|drmld)");
    private static final String USER_AGENT = "Mozilla/5.0";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final int MAX_API_BYTES = 256 * 1024;
    private static final int PROBE_BYTES = 4096;

    /** Overridden in unit tests. */
    static String apiBase = "https://vdn.live.cntv.cn/api2/liveHtml5.do";

    private CctvLiveResolver() {
    }

    static boolean matches(URI uri) {
        return channel(uri) != null;
    }

    @Nullable
    static String channel(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getPath() == null) {
            return null;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!HOST.matcher(host).matches()) {
            return null;
        }
        Matcher m = PATH.matcher(uri.getPath());
        return m.matches() ? m.group(1) : null;
    }

    @Nullable
    static String title(URI uri) {
        String ch = channel(uri);
        return ch == null ? null : ch.toUpperCase(Locale.ROOT) + " ライブ";
    }

    static NativeMediaResolver.Prepared resolve(URI source, int maxHeight) throws IOException, InterruptedException {
        return resolve(NativeMediaResolver.HTTP, source, maxHeight);
    }

    static NativeMediaResolver.Prepared resolve(HttpClient http, URI source, int maxHeight)
            throws IOException, InterruptedException {
        String ch = channel(source);
        if (ch == null) {
            throw new IOException("Not a supported CCTV live URL");
        }
        String url = source.toString().strip();
        String endpoint = apiBase + "?channel=pa://cctv_p2p_hd" + ch + "&client=html5";
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(TIMEOUT)
                .header("Referer", url)
                .header("User-Agent", USER_AGENT)
                .GET().build();
        HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        byte[] raw;
        try (InputStream in = resp.body()) {
            if (resp.statusCode() / 100 != 2) {
                throw new IOException("CCTV live API returned HTTP " + resp.statusCode());
            }
            raw = in.readNBytes(MAX_API_BYTES);
        }
        String text = new String(raw, StandardCharsets.UTF_8);
        JsonObject data = parseHtml5VideoData(text);
        String ack = NativeMedia.text(data, "ack", "");
        String pub = NativeMedia.text(data, "public", "");
        if (!"yes".equals(ack) || !"1".equals(pub)) {
            throw new IOException("CCTV live stream is unavailable or region-restricted");
        }
        JsonObject choices = data.has("hls_url") && data.get("hls_url").isJsonObject()
                ? data.getAsJsonObject("hls_url") : new JsonObject();
        URI stream = null;
        for (int index : new int[] {5, 4, 3, 2, 1}) {
            JsonElement elem = choices.get("hls" + index);
            if (elem == null || !elem.isJsonPrimitive()) {
                continue;
            }
            String candidate = elem.getAsString();
            if (!(candidate.startsWith("https://") || candidate.startsWith("http://"))
                    || DRM_QUERY.matcher(candidate).find()) {
                continue;
            }
            URI candUri;
            try {
                candUri = URI.create(candidate);
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            String path = candUri.getPath() == null ? "" : candUri.getPath().toLowerCase(Locale.ROOT);
            if (path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".gif")
                    || candUri.getHost() == null || !Set.of("http", "https").contains(candUri.getScheme().toLowerCase(Locale.ROOT))) {
                continue;
            }
            try {
                HttpRequest probeReq = HttpRequest.newBuilder(candUri)
                        .timeout(TIMEOUT)
                        .header("Referer", url)
                        .header("User-Agent", USER_AGENT)
                        .GET().build();
                HttpResponse<InputStream> probeResp = http.send(probeReq, HttpResponse.BodyHandlers.ofInputStream());
                String head;
                try (InputStream pin = probeResp.body()) {
                    if (probeResp.statusCode() / 100 != 2) {
                        continue;
                    }
                    head = new String(pin.readNBytes(PROBE_BYTES), StandardCharsets.UTF_8);
                }
                if (!head.isEmpty() && head.charAt(0) == '\uFEFF') {
                    head = head.substring(1);
                }
                head = head.stripLeading();
                if (head.startsWith("#EXTM3U") && !head.contains("SAMPLE-AES") && !head.contains("KEYFORMAT=")) {
                    stream = candUri;
                    break;
                }
            } catch (IOException ignored) {
                // Try the next quality feed.
            }
        }
        if (stream == null) {
            throw new IOException("No playable CCTV live HLS feed found");
        }
        String liveTitle = ch.toUpperCase(Locale.ROOT) + " ライブ";
        Streams.foundTitle(url, liveTitle, null);
        List<String> options = new ArrayList<>();
        options.add(":http-user-agent=" + USER_AGENT);
        options.add(":http-referrer=" + url);
        if (maxHeight > 0) {
            options.add(":adaptive-maxheight=" + maxHeight);
        }
        return NativeMediaResolver.Prepared.of(stream, true, null, 0, options);
    }

    /** Safely decodes the JSON object after {@code html5VideoData = '}, never executing trailing JavaScript. */
    static JsonObject parseHtml5VideoData(String text) throws IOException {
        Matcher m = HTML5_DATA.matcher(text);
        if (!m.find()) {
            return JsonParser.parseString(text).getAsJsonObject();
        }
        String slice = extractJsonObject(text, m.end());
        return JsonParser.parseString(slice).getAsJsonObject();
    }

    private static String extractJsonObject(String text, int start) throws IOException {
        int i = start;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        if (i >= text.length() || text.charAt(i) != '{') {
            throw new IOException("Expected JSON object in CCTV live response");
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int j = i; j < text.length(); j++) {
            char c = text.charAt(j);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else {
                if (c == '"') {
                    inString = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    if (--depth == 0) {
                        return text.substring(i, j + 1);
                    }
                }
            }
        }
        throw new IOException("Unterminated JSON object in CCTV live response");
    }
}
