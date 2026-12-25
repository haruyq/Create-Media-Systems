package org.haruyq.mediasystems.screen;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

class ScreenSoundTest {
    @Test
    void resolvesSupportedPlatforms() {
        assertEquals("windows-x86_64", ScreenSound.platform("Windows 11", "amd64"));
        assertEquals("windows-x86_64", ScreenSound.platform("Windows 11", "aarch64"));
        assertEquals("linux-x86_64", ScreenSound.platform("Linux", "amd64"));
        assertEquals("linux-aarch64", ScreenSound.platform("Linux", "aarch64"));
        assertEquals("macos-x86_64", ScreenSound.platform("Mac OS X", "x86_64"));
        assertEquals("macos-aarch64", ScreenSound.platform("Mac OS X", "aarch64"));
        assertNull(ScreenSound.platform("FreeBSD", "amd64"));
        assertNull(ScreenSound.platform("Linux", "x86"));
    }

    @Test
    void bundlesHelpersForEverySupportedPlatform() throws Exception {
        for (String platform : List.of("windows-x86_64", "linux-x86_64", "linux-aarch64", "macos-x86_64", "macos-aarch64")) {
            String path = ScreenSound.resourcePath(platform);
            try (InputStream in = ScreenSound.class.getResourceAsStream(path)) {
                assertNotNull(in, "Missing bundled screen-audio helper: " + path);
                assertTrue(in.readAllBytes().length > 4096, "Bundled screen-audio helper looks empty: " + path);
            }
        }
    }
}
