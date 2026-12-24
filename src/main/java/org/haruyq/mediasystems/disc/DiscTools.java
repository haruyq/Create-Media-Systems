package org.haruyq.mediasystems.disc;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipFile;

import org.haruyq.mediasystems.Downloads;

import com.sun.jna.Platform;

public final class DiscTools {
    private static final String VERSION = "9.0.2-cms-dvd1";
    private static final String ROOT = "ffmpeg-" + VERSION + "/";
    private static final URI DOWNLOAD = URI.create("https://github.com/haruyq/Create-Media-Systems/releases/download/disc-ffmpeg-"
            + VERSION + "/ffmpeg-" + VERSION + "-win64.zip");
    private static final String SHA256 = "e54ccd2c7761ef23b01fe0567972dabeb96bcda9633405963cdd4ef54900c9c1";
    private static final String PREVIOUS = "9.0.2-win64";
    private static final String PREVIOUS_SHA256 = "8d31e162f1616e37aab3fa2db991b97e1b8dbeb1c8465fd81a81be16ff91b328";
    private static final int MAX_DOWNLOAD = 256 * 1024 * 1024;
    private static final int MAX_UNPACKED = 768 * 1024 * 1024;

    public record Installed(String ffmpeg, String ffprobe) {}

    private DiscTools() {
    }

    public static Installed ensure(Path directory, String ffmpeg, String ffprobe, Runnable downloading) throws IOException {
        boolean autoFfmpeg = automatic(directory, ffmpeg, "ffmpeg"), autoFfprobe = automatic(directory, ffprobe, "ffprobe");
        if (!autoFfmpeg && !autoFfprobe) {
            return new Installed(ffmpeg, ffprobe);
        }
        // Windows on ARM runs the x64 build too (Windows 11 emulates it); elsewhere it is the computer's own, from PATH.
        if (!Platform.isWindows() || !Platform.is64Bit()) {
            return new Installed(autoFfmpeg ? "ffmpeg" : ffmpeg, autoFfprobe ? "ffprobe" : ffprobe);
        }
        Path installed = install(directory, DOWNLOAD, SHA256, downloading);
        return new Installed(autoFfmpeg ? installed.resolve("ffmpeg.exe").toString() : ffmpeg,
                autoFfprobe ? installed.resolve("ffprobe.exe").toString() : ffprobe);
    }

    private static boolean automatic(Path directory, String value, String name) {
        if (value.isBlank() || value.equals(name)) {
            return true;
        }
        try {
            return Path.of(value).toAbsolutePath().normalize()
                    .equals(directory.resolve(PREVIOUS).resolve(name + ".exe").toAbsolutePath().normalize());
        } catch (InvalidPathException invalid) {
            return false;
        }
    }

    static synchronized Path install(Path directory, URI download, String checksum, Runnable downloading) throws IOException {
        Files.createDirectories(directory);
        Path target = directory.resolve(VERSION + "-win64");
        try (var channel = FileChannel.open(directory.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            if (ready(target, checksum)) {
                removePrevious(directory);
                return target;
            }
            downloading.run();
            Path staging = Files.createTempDirectory(directory, "ffmpeg-");
            try {
                Path archive = staging.resolve("download.part");
                download(download, archive, checksum);
                unpack(archive, staging, checksum);
                Files.delete(archive);
                remove(target);
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
                removePrevious(directory);
                return target;
            } finally {
                remove(staging);
            }
        }
    }

    private static void removePrevious(Path directory) throws IOException {
        Path previous = directory.resolve(PREVIOUS), marker = previous.resolve(".complete");
        try {
            if (!previous.toRealPath().equals(directory.toRealPath().resolve(PREVIOUS)) || Files.size(marker) > 8192) {
                return;
            }
            List<String> lines = Files.readAllLines(marker);
            if (lines.isEmpty() || !lines.get(0).equals(PREVIOUS_SHA256)) {
                return;
            }
            List<String> names = lines.stream().skip(1).map(line -> line.split("\t", 2)[0]).toList();
            if (!names.containsAll(List.of("ffmpeg.exe", "ffprobe.exe"))
                    || names.stream().anyMatch(name -> !name.matches("[a-zA-Z0-9_+-][a-zA-Z0-9_.+-]*"))) {
                return;
            }
            Files.deleteIfExists(previous.resolve("ffmpeg.exe"));
            for (String name : names) {
                Files.deleteIfExists(previous.resolve(name));
            }
            Files.delete(marker);
            Files.delete(previous);
        } catch (IOException inUse) {
            // Keep the marker until all managed files are gone, so a later load can retry locked files.
            checkInterrupted();
        }
    }

    private static boolean ready(Path directory, String checksum) {
        Path marker = directory.resolve(".complete");
        try {
            if (Files.size(marker) > 8192) {
                return false;
            }
            List<String> files = Files.readAllLines(marker);
            if (files.isEmpty() || !files.get(0).equals(checksum)
                    || !Files.isRegularFile(directory.resolve("ffmpeg.exe")) || !Files.isRegularFile(directory.resolve("ffprobe.exe"))) {
                return false;
            }
            for (String line : files.subList(1, files.size())) {
                String[] parts = line.split("\t");
                if (parts.length != 2 || !parts[0].matches("[a-zA-Z0-9_.+-]+")
                        || Files.size(directory.resolve(parts[0])) != Long.parseLong(parts[1])) {
                    return false;
                }
            }
            return files.size() > 2;
        } catch (IOException | NumberFormatException incomplete) {
            return false;
        }
    }

    private static void download(URI uri, Path target, String checksum) throws IOException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        try (var output = Files.newOutputStream(target)) {
            Downloads.verified(http, uri, output, checksum, MAX_DOWNLOAD, Duration.ofMinutes(5), "FFmpeg", "retry /cms disc load");
        } finally {
            org.haruyq.mediasystems.platform.MsThreads.closeHttpClient(http);
        }
    }

    private static void unpack(Path archive, Path directory, String checksum) throws IOException {
        List<String> files = new ArrayList<>(List.of(checksum));
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            long total = 0;
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith(ROOT)) {
                    continue;
                }
                name = name.substring(ROOT.length());
                if (!name.matches("bin/(ffmpeg\\.exe|ffprobe\\.exe|[a-zA-Z0-9_+-]+\\.dll)|LICENSE|README\\.txt")) {
                    continue;
                }
                Path file = directory.resolve(name.substring(name.lastIndexOf('/') + 1));
                try (var input = zip.getInputStream(entry); var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[64 * 1024];
                    for (int read; (read = input.read(buffer)) != -1;) {
                        checkInterrupted();
                        if ((total += read) > MAX_UNPACKED) {
                            throw new IOException("FFmpeg archive exceeded its size limit");
                        }
                        output.write(buffer, 0, read);
                    }
                }
                files.add(file.getFileName() + "\t" + Files.size(file));
            }
        }
        for (String name : List.of("ffmpeg.exe", "ffprobe.exe", "LICENSE", "README.txt")) {
            if (!Files.isRegularFile(directory.resolve(name)) || Files.size(directory.resolve(name)) == 0) {
                throw new IOException("FFmpeg archive is incomplete; retry /cms disc load");
            }
        }
        Files.write(directory.resolve(".complete"), files);
    }

    private static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new IOException("FFmpeg setup was cancelled");
        }
    }

    private static void remove(Path directory) throws IOException {
        if (Files.exists(directory)) {
            try (var files = Files.walk(directory)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }
}
