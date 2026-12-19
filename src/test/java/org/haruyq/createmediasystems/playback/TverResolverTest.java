package org.haruyq.createmediasystems.playback;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;

import org.haruyq.createmediasystems.stream.Streams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

class TverResolverTest {
    private final String origContents = TverResolver.contentsBase;
    private final String origPlayer = TverResolver.playerBase;
    private final String origPlayback = TverResolver.playbackBase;
    private final String origSsai = TverResolver.ssaiBase;

    @AfterEach
    void restore() {
        TverResolver.contentsBase = origContents;
        TverResolver.playerBase = origPlayer;
        TverResolver.playbackBase = origPlayback;
        TverResolver.ssaiBase = origSsai;
        Streams.clearClientTitles();
    }

    @Test
    void matchesEpisodesAndLiveUrlsOnly() {
        assertTrue(TverResolver.matches(URI.create("https://tver.jp/episodes/ep123abc")));
        assertTrue(TverResolver.matches(URI.create("https://www.tver.jp/live/ntv")));
        assertTrue(TverResolver.matches(URI.create("https://tver.jp/live/simul/le987xyz")));
        assertTrue(TverResolver.matches(URI.create("https://tver.jp/live/special/le555")));
        assertFalse(TverResolver.matches(URI.create("https://www.youtube.com/watch?v=abc")));
        assertFalse(TverResolver.matches(URI.create("https://tver.jp/mypage")));
    }

    @Test
    void resolvesEpisodeAndLiveSsaiAndRejectsDrm() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        TverResolver.contentsBase = base;
        TverResolver.playerBase = base;
        TverResolver.playbackBase = base;
        TverResolver.ssaiBase = base;

        server.createContext("/contents/api/v2/episodes/epVod1", ex -> json(ex, """
                {"episode":{"title":"Episode One","is_available":true,
                  "player_metadata":{"streaks":{"project_id":"proj1","ovp_player_callback_id":"ref:epVod1"}}}}
                """));
        server.createContext("/contents/api/v2/episodes/epDrm", ex -> json(ex, """
                {"episode":{"title":"DRM Episode","is_available":true,
                  "player_metadata":{"streaks":{"project_id":"proj1","ovp_player_callback_id":"ref:epDrm"}}}}
                """));
        server.createContext("/player/streaks_info_v2.json", ex -> json(ex, """
                {"proj1":{"api_key":{"key01":"k","key02":"k","key03":"k","key04":"k","key05":"k","key06":"k"}},
                 "tver-simul-ntv":{"api_key":{"key01":"k","key02":"k","key03":"k","key04":"k","key05":"k","key06":"k"}}}
                """));
        server.createContext("/v1/projects/proj1/medias/ref:epVod1", ex -> json(ex, """
                {"id":"m1","type":"vod","duration":1800,
                 "sources":[{"type":"application/vnd.apple.mpegurl","src":"https://cdn.tver.test/vod.m3u8"}]}
                """));
        server.createContext("/v1/projects/proj1/medias/ref:epDrm", ex -> json(ex, """
                {"id":"m2","type":"vod",
                 "sources":[{"type":"application/vnd.apple.mpegurl","src":"https://cdn.tver.test/drm.m3u8",
                             "key_systems":{"com.widevine.alpha":{}}}]}
                """));
        server.createContext("/v1/projects/tver-simul-ntv/medias/ref:simul-ntv", ex -> json(ex, """
                {"id":"live1","type":"live",
                 "sources":[{"id":"src1","type":"application/x-mpegurl","src":"https://cdn.tver.test/live.m3u8","ssai":{}}]}
                """));
        server.createContext("/v1/projects/tver-simul-ntv/medias/live1/ssai/session", ex -> json(ex, """
                [{"query":"?sess=xyz"}]
                """));
        server.start();
        try {
            HttpClient http = HttpClient.newHttpClient();
            NativeMediaResolver.Prepared vod = TverResolver.resolve(http, URI.create("https://tver.jp/episodes/epVod1"), 720);
            assertEquals(URI.create("https://cdn.tver.test/vod.m3u8"), vod.uri());
            assertFalse(vod.live());
            assertEquals(1800.0, vod.duration(), 1e-6);
            assertTrue(vod.options().contains(":adaptive-maxheight=720"));
            assertEquals("Episode One", Streams.title("https://tver.jp/episodes/epVod1").getString());

            NativeMediaResolver.Prepared live = TverResolver.resolve(http, URI.create("https://tver.jp/live/ntv"), 0);
            assertEquals(URI.create("https://cdn.tver.test/live.m3u8?sess=xyz"), live.uri());
            assertTrue(live.live());

            IOException drmError = assertThrows(IOException.class,
                    () -> TverResolver.resolve(http, URI.create("https://tver.jp/episodes/epDrm"), 0));
            assertTrue(drmError.getMessage().contains("DRM"));
        } finally {
            server.stop(0);
        }
    }

    private static void json(com.sun.net.httpserver.HttpExchange ex, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, bytes.length);
        try (var out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
