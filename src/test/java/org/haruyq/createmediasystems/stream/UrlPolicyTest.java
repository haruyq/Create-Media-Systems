package org.haruyq.createmediasystems.stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class UrlPolicyTest {
    private static final List<String> HOSTS = List.of("youtube.com", "youtu.be", "discordapp.com");

    @Test
    void allowsListedHostsAndSubdomainsOnly() {
        assertTrue(UrlPolicy.isAllowed("https://www.youtube.com/watch?v=abc", HOSTS));
        assertTrue(UrlPolicy.isAllowed("https://cdn.discordapp.com/attachments/1/2/a.mp3", HOSTS));
        assertFalse(UrlPolicy.isAllowed("https://evilyoutube.com/watch?v=abc", HOSTS));
        assertFalse(UrlPolicy.isAllowed("https://youtube.com.evil.net/x", HOSTS));
        assertFalse(UrlPolicy.isAllowed("file://youtube.com/etc/passwd", HOSTS));
        assertFalse(UrlPolicy.isAllowed("not a url", HOSTS));
    }

    @Test
    void rtspStillNeedsExplicitServerHostPermission() {
        assertTrue(UrlPolicy.isAllowed("rtsp://camera.test:8554/main", List.of("camera.test")));
        assertFalse(UrlPolicy.isAllowed("rtsp://camera.test.evil:8554/main", List.of("camera.test")));
        assertFalse(UrlPolicy.isAllowed("rtsp://camera.test:65536/main", List.of("camera.test")));
        assertFalse(UrlPolicy.isAllowed("file://camera.test/main", List.of("camera.test")));
    }
}
