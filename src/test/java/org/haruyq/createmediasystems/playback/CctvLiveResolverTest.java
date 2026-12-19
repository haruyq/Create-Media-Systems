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

class CctvLiveResolverTest {
    private final String origApiBase = CctvLiveResolver.apiBase;

    @AfterEach
    void restore() {
        CctvLiveResolver.apiBase = origApiBase;
        Streams.clearClientTitles();
    }

    @Test
    void matchesCctvAndCgtnLiveUrls() {
        assertTrue(CctvLiveResolver.matches(URI.create("https://tv.cctv.com/live/cctv13/")));
        assertTrue(CctvLiveResolver.matches(URI.create("https://tv.cctv.com/live/cgtn/")));
        assertEquals("CCTV13 ライブ", CctvLiveResolver.title(URI.create("https://tv.cctv.com/live/cctv13/")));
        assertFalse(CctvLiveResolver.matches(URI.create("https://news.cctv.com/2024/video.shtml")));
    }

    @Test
    void parsesHtml5VideoDataAndSkipsDrmAndPlaceholderFeeds() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        CctvLiveResolver.apiBase = base + "/api2/liveHtml5.do";

        server.createContext("/api2/liveHtml5.do", ex -> {
            String js = "var html5VideoData = '{\"ack\":\"yes\",\"public\":\"1\",\"hls_url\":{"
                    + "\"hls5\":\"" + base + "/drm.m3u8?drm=1\","
                    + "\"hls4\":\"" + base + "/placeholder.jpg\","
                    + "\"hls3\":\"" + base + "/encrypted.m3u8\","
                    + "\"hls2\":\"" + base + "/clean.m3u8\"}}'; getHtml5VideoData(html5VideoData);";
            byte[] bytes = js.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            try (var out = ex.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.createContext("/encrypted.m3u8", ex -> reply(ex, "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES\n"));
        server.createContext("/clean.m3u8", ex -> reply(ex, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\nseg.m3u8\n"));
        server.start();
        try {
            NativeMediaResolver.Prepared prepared = CctvLiveResolver.resolve(HttpClient.newHttpClient(),
                    URI.create("https://tv.cctv.com/live/cctv13/"), 1080);
            assertEquals(URI.create(base + "/clean.m3u8"), prepared.uri());
            assertTrue(prepared.live());
            assertTrue(prepared.options().contains(":adaptive-maxheight=1080"));
            assertEquals("CCTV13 ライブ", Streams.title("https://tv.cctv.com/live/cctv13/").getString());
        } finally {
            server.stop(0);
        }
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(200, bytes.length);
        try (var out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
