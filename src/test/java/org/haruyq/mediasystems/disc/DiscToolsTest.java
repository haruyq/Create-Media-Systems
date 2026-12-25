package org.haruyq.mediasystems.disc;

import org.haruyq.mediasystems.platform.MsThreads;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

class DiscToolsTest {
    @TempDir Path directory;

    @Test
    void cancelsAStalledDownloadAndCleansUp() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 1024);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        server.start();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread loading = MsThreads.startDaemon(() -> {
            try {
                DiscTools.install(directory, URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "0".repeat(64), () -> {});
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            loading.interrupt();
            loading.join(5000);
            assertFalse(loading.isAlive(), "Cancelling must not wait for the download server");
            assertInstanceOf(IOException.class, failure.get());
            try (var files = Files.list(directory)) {
                assertEquals(List.of(".lock"), files.map(file -> file.getFileName().toString()).toList());
            }
        } finally {
            release.countDown();
            server.stop(0);
            loading.interrupt();
            loading.join(5000);
        }
    }

    @Test
    void preservesCustomToolsWithoutDownloading() throws Exception {
        var tools = DiscTools.ensure(directory, "C:/Custom/ffmpeg.exe", "C:/Custom/ffprobe.exe", () -> fail("Downloaded custom tools"));
        assertEquals("C:/Custom/ffmpeg.exe", tools.ffmpeg());
        assertEquals("C:/Custom/ffprobe.exe", tools.ffprobe());
        try (var files = Files.list(directory)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void verifiesDownloadsReusesThemOfflineAndRepairsMissingLibraries() throws Exception {
        byte[] archive = archive(true);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ffmpeg.zip", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, archive.length);
                exchange.getResponseBody().write(archive);
            }
        });
        server.start();
        URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/ffmpeg.zip");
        AtomicInteger downloads = new AtomicInteger();
        Path previous = previous();
        try {
            assertThrows(IOException.class, () -> DiscTools.install(directory, uri, "0".repeat(64), downloads::incrementAndGet));
            assertTrue(Files.isRegularFile(previous.resolve("ffmpeg.exe")));
            try (var files = Files.list(directory)) {
                assertEquals(List.of(".lock", "9.0.2-win64"), files.map(file -> file.getFileName().toString()).sorted().toList());
            }
            Path installed = DiscTools.install(directory, uri, hash, downloads::incrementAndGet);
            assertFalse(Files.exists(previous));
            assertTrue(Files.isRegularFile(installed.resolve("ffmpeg.exe")));
            assertTrue(Files.isRegularFile(installed.resolve("ffprobe.exe")));
            assertTrue(Files.isRegularFile(installed.resolve("LICENSE")));
            assertFalse(Files.exists(directory.resolve("escaped.exe")));
            Files.delete(installed.resolve("libstdc++-6.dll"));
            assertEquals(installed, DiscTools.install(directory, uri, hash, downloads::incrementAndGet));
            assertTrue(Files.isRegularFile(installed.resolve("libstdc++-6.dll")));
            assertEquals(3, downloads.get());
            server.stop(0);
            Files.delete(previous().resolve("ffmpeg.exe"));
            assertEquals(installed, DiscTools.install(directory, uri, hash, () -> fail("Cached tools must work offline")));
            assertFalse(Files.exists(previous), "retry a partially removed old installation even when the new one is cached");
            Files.createDirectories(previous);
            Files.writeString(previous.resolve("ffmpeg.exe"), "custom");
            DiscTools.install(directory, uri, hash, () -> fail("Downloaded twice"));
            assertEquals("custom", Files.readString(previous.resolve("ffmpeg.exe")), "an unmarked folder is not managed");
            previous();
            Files.writeString(previous.resolve(".complete"), "../outside\t1\n", java.nio.file.StandardOpenOption.APPEND);
            DiscTools.install(directory, uri, hash, () -> fail("Downloaded twice"));
            assertTrue(Files.exists(previous.resolve("ffmpeg.exe")), "reject paths outside the old installation before deleting anything");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsIncompleteArchives() throws Exception {
        byte[] archive = archive(false);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, archive.length);
                exchange.getResponseBody().write(archive);
            }
        });
        server.start();
        try {
            assertThrows(IOException.class, () -> DiscTools.install(directory,
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), hash, () -> {}));
            try (var files = Files.list(directory)) {
                assertEquals(List.of(".lock"), files.map(file -> file.getFileName().toString()).toList(),
                        "nothing of the incomplete archive is left installed");
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void resolvesBuildsForWindowsLinuxAndMacos() {
        assertEquals("win64", DiscTools.buildFor("Windows 11", "amd64").id());
        assertEquals("win64", DiscTools.buildFor("Windows 11", "aarch64").id());
        assertEquals("linux-x86_64", DiscTools.buildFor("Linux", "amd64").id());
        assertEquals("linux-aarch64", DiscTools.buildFor("Linux", "aarch64").id());
        assertEquals("macos-x86_64", DiscTools.buildFor("Mac OS X", "x86_64").id());
        assertEquals("macos-aarch64", DiscTools.buildFor("Mac OS X", "aarch64").id());
        assertNull(DiscTools.buildFor("Linux", "x86"));
        assertNull(DiscTools.buildFor("FreeBSD", "amd64"));
    }

    @Test
    void unpacksUnixArchivesWithSharedLibrariesAndExecutableBits() throws Exception {
        for (var entry : List.of(
                new String[]{"linux-x86_64", "bin/libdvdcss.so.2"},
                new String[]{"macos-aarch64", "bin/libdvdcss.2.dylib"})) {
            byte[] archive = unixArchive(entry[1]);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive));
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/ffmpeg.zip", exchange -> {
                try (exchange) {
                    exchange.sendResponseHeaders(200, archive.length);
                    exchange.getResponseBody().write(archive);
                }
            });
            server.start();
            try {
                URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/ffmpeg.zip");
                Path installed = DiscTools.install(directory, new DiscTools.Build(entry[0], uri, hash, false), () -> {});
                assertTrue(Files.isRegularFile(installed.resolve("ffmpeg")));
                assertTrue(Files.isRegularFile(installed.resolve("ffprobe")));
                assertTrue(Files.isRegularFile(installed.resolve(entry[1].substring(4))));
                assertTrue(Files.isRegularFile(installed.resolve("LICENSE")));
                assertTrue(installed.resolve("ffmpeg").toFile().canExecute());
                assertTrue(installed.resolve("ffprobe").toFile().canExecute());
                assertFalse(Files.exists(directory.resolve("escaped")));
            } finally {
                server.stop(0);
            }
        }
    }

    private static byte[] unixArchive(String libPath) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String name : List.of("bin/ffmpeg", "bin/ffprobe", libPath, "LICENSE", "README.txt", "bin/../../escaped")) {
                zip.putNextEntry(new ZipEntry("ffmpeg-9.0.2-cms-dvd1/" + name));
                zip.write(new byte[]{1, 2, 3});
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private Path previous() throws Exception {
        Path previous = Files.createDirectories(directory.resolve("9.0.2-win64"));
        Files.writeString(previous.resolve("ffmpeg.exe"), "old");
        Files.writeString(previous.resolve("ffprobe.exe"), "old");
        Files.writeString(previous.resolve(".complete"), "8d31e162f1616e37aab3fa2db991b97e1b8dbeb1c8465fd81a81be16ff91b328\n"
                + "ffmpeg.exe\t3\nffprobe.exe\t3\n");
        return previous;
    }

    private static byte[] archive(boolean complete) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String name : List.of("bin/ffmpeg.exe", "bin/ffprobe.exe", "bin/libstdc++-6.dll", "LICENSE", "README.txt", "bin/../../escaped.exe")) {
                if (!complete && name.endsWith("ffprobe.exe")) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry("ffmpeg-9.0.2-cms-dvd1/" + name));
                zip.write(new byte[]{1, 2, 3});
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
