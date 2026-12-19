package org.haruyq.createmediasystems.playback;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.haruyq.createmediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Client-side TVer episode and live broadcast resolver (ported from CMS-API's tver.py). Queries TVer's public
 * contents API and STREAKS playback API directly from this client so playback needs no external relay.
 */
final class TverResolver {
    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://(?:www\\.)?tver\\.jp/(?:episodes?/(?<episode>ep[a-zA-Z0-9]+)"
                    + "|live/(?:(?<channel>ntv|ex|tbs|tx|cx)|(?<kind>simul|special)/(?<id>le[a-zA-Z0-9]+)))/*(?:[?#].*)?");
    private static final Map<String, String> CHANNELS = Map.of(
            "ntv", "日テレ",
            "ex", "テレビ朝日",
            "tbs", "TBS",
            "tx", "テレ東",
            "cx", "フジテレビ");
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";
    private static final Set<String> HLS_TYPES = Set.of("application/x-mpegurl", "application/vnd.apple.mpegurl");
    private static final Pattern SAFE_ID = Pattern.compile("[\\w-]+");
    private static final Pattern SAFE_MEDIA = Pattern.compile("[\\w:-]+");
    private static final ZoneId JST = ZoneId.of("Asia/Tokyo");
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    /** Endpoint roots; overridden in unit tests. */
    static String contentsBase = "https://contents-api.tver.jp";
    static String playerBase = "https://player.tver.jp";
    static String playbackBase = "https://playback.api.streaks.jp";
    static String ssaiBase = "https://ssai.api.streaks.jp";

    private TverResolver() {
    }

    static boolean matches(URI uri) {
        return uri != null && URL_PATTERN.matcher(uri.toString().strip()).matches();
    }

    static NativeMediaResolver.Prepared resolve(URI source, int maxHeight) throws IOException, InterruptedException {
        return resolve(NativeMediaResolver.HTTP, source, maxHeight);
    }

    static NativeMediaResolver.Prepared resolve(HttpClient http, URI source, int maxHeight)
            throws IOException, InterruptedException {
        String url = source.toString().strip();
        Matcher match = URL_PATTERN.matcher(url);
        if (!match.matches()) {
            throw new IOException("Not a supported TVer URL");
        }
        String episode = match.group("episode");
        String channel = match.group("channel");
        String kind = match.group("kind");
        String id = match.group("id");
        boolean live = episode == null;
        String project;
        String media;
        String title;
        String apiKey = null;

        if (channel != null) {
            project = "tver-simul-" + channel;
            media = "ref:simul-" + channel;
            title = CHANNELS.get(channel);
        } else {
            String path;
            String field;
            if (episode != null) {
                path = "v2/episodes/" + episode;
                field = "episode";
            } else if ("simul".equals(kind)) {
                path = "v1/realtime_episodes/" + id;
                field = "realtime_episode";
            } else {
                path = "v2/live_episodes/" + id;
                field = "live_episode";
            }
            JsonObject root = getJson(http, contentsBase + "/contents/api/" + path, url,
                    Map.of("x-tver-platform-type", "web"));
            JsonObject content = object(root, field);
            if (content == null) {
                throw new IOException("TVer did not return program metadata");
            }
            if (content.has("is_available") && content.get("is_available").isJsonPrimitive()
                    && !content.get("is_available").getAsBoolean()) {
                throw new IOException("This TVer program is unavailable or has expired");
            }
            String startAt = NativeMedia.text(content, "start_at", "");
            if (live && !startAt.isEmpty()) {
                try {
                    if (Instant.parse(startAt).isAfter(Instant.now())) {
                        throw new IOException("This TVer live program has not started yet");
                    }
                } catch (RuntimeException ignored) {
                    // Non-ISO timestamp; continue to playback check.
                }
            }
            title = NativeMedia.text(content, "title", "");
            if (episode != null) {
                JsonObject meta = object(content, "player_metadata");
                JsonObject streaks = object(meta, "streaks");
                project = NativeMedia.text(streaks, "project_id", "");
                media = NativeMedia.text(streaks, "ovp_player_callback_id", "");
            } else {
                JsonObject streaks = object(content, "simul".equals(kind) ? "live_video" : "player_metadata");
                project = NativeMedia.text(streaks, "project_id", "");
                media = NativeMedia.text(streaks, "media_id", "");
                String key = NativeMedia.text(streaks, "api_key", "");
                apiKey = key.isEmpty() ? null : key;
            }
        }

        if (!SAFE_ID.matcher(project).matches() || !SAFE_MEDIA.matcher(media).matches()) {
            throw new IOException("Invalid STREAKS metadata");
        }
        if (apiKey == null) {
            int month = ZonedDateTime.now(JST).getMonthValue();
            String slot = "key0" + (month % 6 == 0 ? 6 : month % 6);
            JsonObject info = getJson(http, playerBase + "/player/streaks_info_v2.json", url, Map.of());
            JsonObject projObj = object(info, project);
            JsonObject keys = object(projObj, "api_key");
            apiKey = NativeMedia.text(keys, slot, "");
            if (apiKey.isEmpty()) {
                throw new IOException("Missing STREAKS API key");
            }
        }

        JsonObject playback = getJson(http, playbackBase + "/v1/projects/" + project + "/medias/" + media, url,
                Map.of("X-Streaks-Api-Key", apiKey, "Accept", "application/json"));
        String playbackType = NativeMedia.text(playback, "type", "");
        live = "live".equals(playbackType) || "linear".equals(playbackType);
        double duration = 0;
        if (!live && playback.has("duration") && playback.get("duration").isJsonPrimitive()) {
            try {
                double d = playback.get("duration").getAsDouble();
                if (Double.isFinite(d) && d > 0) {
                    duration = d;
                }
            } catch (RuntimeException ignored) {
            }
        }

        if (!title.isBlank()) {
            Streams.foundTitle(url, title, duration > 0 ? duration : null);
        }

        JsonArray sources = playback.has("sources") && playback.get("sources").isJsonArray()
                ? playback.getAsJsonArray("sources") : new JsonArray();
        boolean drm = false;
        for (JsonElement element : sources) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject srcObj = element.getAsJsonObject();
            JsonElement keySystems = srcObj.get("key_systems");
            if (keySystems != null && !keySystems.isJsonNull()
                    && (!keySystems.isJsonObject() || !keySystems.getAsJsonObject().isEmpty())) {
                drm = true;
                continue;
            }
            boolean ssai = srcObj.has("ssai") && srcObj.get("ssai").isJsonObject();
            String type = NativeMedia.text(srcObj, "type", "").toLowerCase(Locale.ROOT);
            if (!HLS_TYPES.contains(type) || (ssai && !live)) {
                continue;
            }
            String src = NativeMedia.text(srcObj, "src", "");
            if (src.isEmpty()) {
                continue;
            }
            if (ssai) {
                String playbackId = NativeMedia.text(playback, "id", "");
                String sourceId = NativeMedia.text(srcObj, "id", "");
                JsonObject body = new JsonObject();
                body.addProperty("id", sourceId);
                JsonElement ssaiResp = postJson(http, ssaiBase + "/v1/projects/" + project + "/medias/"
                        + playbackId + "/ssai/session", url, body);
                if (!ssaiResp.isJsonArray() || ssaiResp.getAsJsonArray().isEmpty()) {
                    throw new IOException("Live playback session missing");
                }
                String query = NativeMedia.text(ssaiResp.getAsJsonArray().get(0).getAsJsonObject(), "query", "")
                        .replaceFirst("^[?&]+", "");
                if (!query.isEmpty()) {
                    src += (src.contains("?") ? "&" : "?") + query;
                }
            }
            URI mediaUri = URI.create(src);
            if (mediaUri.getHost() == null || !Set.of("http", "https").contains(mediaUri.getScheme().toLowerCase(Locale.ROOT))) {
                throw new IOException("Invalid TVer HLS URL");
            }
            List<String> options = new ArrayList<>();
            options.add(":http-user-agent=" + USER_AGENT);
            options.add(":http-referrer=" + url);
            if (maxHeight > 0) {
                options.add(":adaptive-maxheight=" + maxHeight);
            }
            return NativeMediaResolver.Prepared.of(mediaUri, live, null, duration, options);
        }
        throw new IOException(drm ? "This TVer program uses DRM, which can't be played" : "No playable TVer HLS source");
    }

    /** Fast metadata-only lookup for TVer titles (used by client title cache on server miss). */
    @Nullable
    static YtDlp.Metadata metadata(URI source) throws IOException, InterruptedException {
        return metadata(NativeMediaResolver.HTTP, source);
    }

    @Nullable
    static YtDlp.Metadata metadata(HttpClient http, URI source) throws IOException, InterruptedException {
        String url = source.toString().strip();
        Matcher match = URL_PATTERN.matcher(url);
        if (!match.matches()) {
            return null;
        }
        String channel = match.group("channel");
        if (channel != null) {
            return new YtDlp.Metadata(CHANNELS.get(channel), null);
        }
        String episode = match.group("episode");
        String kind = match.group("kind");
        String id = match.group("id");
        String path;
        String field;
        if (episode != null) {
            path = "v2/episodes/" + episode;
            field = "episode";
        } else if ("simul".equals(kind)) {
            path = "v1/realtime_episodes/" + id;
            field = "realtime_episode";
        } else {
            path = "v2/live_episodes/" + id;
            field = "live_episode";
        }
        JsonObject root = getJson(http, contentsBase + "/contents/api/" + path, url,
                Map.of("x-tver-platform-type", "web"));
        JsonObject content = object(root, field);
        String title = NativeMedia.text(content, "title", "").strip();
        return title.isEmpty() ? null : new YtDlp.Metadata(title, null);
    }

    private static JsonObject getJson(HttpClient http, String endpoint, String referer, Map<String, String> extra)
            throws IOException, InterruptedException {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Origin", "https://tver.jp")
                .header("Referer", referer);
        extra.forEach(req::header);
        HttpResponse<String> resp = http.send(req.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() / 100 != 2) {
            throw new IOException("TVer API returned HTTP " + resp.statusCode());
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    private static JsonElement postJson(HttpClient http, String endpoint, String referer, JsonObject body)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Origin", "https://tver.jp")
                .header("Referer", referer)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() / 100 != 2) {
            throw new IOException("TVer SSAI API returned HTTP " + resp.statusCode());
        }
        return JsonParser.parseString(resp.body());
    }

    @Nullable
    private static JsonObject object(@Nullable JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
            return null;
        }
        return parent.getAsJsonObject(key);
    }
}
