package org.haruyq.createmediasystems.stream;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TitleCacheTest {
    @AfterEach
    void cleanup() {
        TitleCache.serverStopped();
        Streams.serverStopped();
        Streams.clearClientTitles();
    }

    @Test
    void persistsTitlesAndDurationsAcrossReopen(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("data").resolve("create_media_systems_titles.db");
        try (TitleCache.Store store = new TitleCache.Store(db, 100)) {
            store.put(TitleCache.key("https://www.youtube.com/watch?v=abc"), "Song A", 183.5);
            store.put(TitleCache.key("https://www.bilibili.com/ja/video/BV1PRtf6UE9x/?p=2"), "Bili Video", null);
            assertEquals(2, store.size());
        }
        assertTrue(Files.isRegularFile(db));

        // Reopen from disk to verify real SQLite persistence.
        try (TitleCache.Store reopened = new TitleCache.Store(db, 100)) {
            Optional<TitleCache.Entry> a = reopened.get(TitleCache.key("https://www.youtube.com/watch?v=abc"));
            assertTrue(a.isPresent());
            assertEquals("Song A", a.get().title());
            assertEquals(183.5, a.get().duration(), 1e-6);

            // Localized bilibili URL canonicalizes to the same row.
            String canonicalBili = TitleCache.key("https://www.bilibili.com/video/BV1PRtf6UE9x/?p=2");
            Optional<TitleCache.Entry> b = reopened.get(canonicalBili);
            assertTrue(b.isPresent());
            assertEquals("Bili Video", b.get().title());
            assertNull(b.get().duration());

            // Updating title without duration preserves existing duration; putDuration fills missing duration.
            reopened.put(TitleCache.key("https://www.youtube.com/watch?v=abc"), "Song A (Remaster)", null);
            Optional<TitleCache.Entry> updatedA = reopened.get(TitleCache.key("https://www.youtube.com/watch?v=abc"));
            assertEquals("Song A (Remaster)", updatedA.orElseThrow().title());
            assertEquals(183.5, updatedA.orElseThrow().duration(), 1e-6);

            reopened.putDuration(canonicalBili, 420.0);
            assertEquals(420.0, reopened.get(canonicalBili).orElseThrow().duration(), 1e-6);
        }
    }

    @Test
    void prunesOldestRowsPastCapacity(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("titles.db");
        try (TitleCache.Store store = new TitleCache.Store(db, 3)) {
            for (int i = 0; i < 5; i++) {
                store.put("https://example.test/v" + i, "Title " + i, null);
                Thread.sleep(5);
            }
            store.prune();
            assertEquals(3, store.size());
            assertTrue(store.get("https://example.test/v0").isEmpty());
            assertTrue(store.get("https://example.test/v1").isEmpty());
            assertTrue(store.get("https://example.test/v4").isPresent());
        }
    }

    @Test
    void sanitizesControlCharsAndIntegratesWithStreams(@TempDir Path dir) {
        assertEquals("Hello World", TitleCache.sanitizeTitle("  Hello\r\n\tWorld\u0000  "));
        assertEquals(TitleCache.MAX_TITLE_LENGTH, TitleCache.sanitizeTitle("a".repeat(1000)).length());

        Path db = dir.resolve("cms_titles.db");
        TitleCache.open(db);
        String url = "https://www.youtube.com/watch?v=cached123";
        TitleCache.put(url, "Cached Title", 95.0);
        assertEquals(95.0, Streams.duration(url), 1e-6);
        Streams.TrackInfo info = Streams.info(url).join();
        assertEquals("Cached Title", info.title());
        assertEquals(95.0, info.duration(), 1e-6);

        // Reopen server cache to verify Streams.duration loads from SQLite on cold memory.
        TitleCache.serverStopped();
        Streams.serverStopped();
        TitleCache.open(db);
        assertEquals(95.0, Streams.duration(url), 1e-6);
    }
}
