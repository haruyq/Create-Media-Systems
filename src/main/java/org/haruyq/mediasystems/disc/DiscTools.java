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
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipFile;

import org.haruyq.mediasystems.Downloads;
import org.jetbrains.annotations.Nullable;

public final class DiscTools {
    private static final String VERSION = "9.0.2-cms-dvd1";
    private static final String ROOT = "ffmpeg-" + VERSION + "/";
    private static final String RELEASE_BASE = "https://github.com/haruyq/Media-Systems/releases/download/disc-ffmpeg-"
            + VERSION + "/ffmpeg-" + VERSION + "-";
    private static final Map<String, Build> BUILDS = Map.of(
            "win64", build("win64", "e54ccd2c7761ef23b01fe0567972dabeb96bcda9633405963cdd4ef54900c9c1", true),
            "linux-x86_64", build("linux-x86_64", "f8b1457f90a878bb4febb013df54b6572edb2ea95acbcf6d18e93a5ce9ead306", false),
            "linux-aarch64", build("linux-aarch64", "21cf87e4c825035aa36a3a78739f5330e5ffb746506681ff31b07aa904010a1e", false),
            "macos-x86_64", build("macos-x86_64", "c008e6adb1b7026d02a46573a30d1af45a5f63a2eae6c6b36c17736beeccd5bc", false),
            "macos-aarch64", build("macos-aarch64", "f9288c8dee2cb39405c0072f3243f2ce0de760a26489045be60da02e723b4a0b", false));
    private static final String PREVIOUS = "9.0.2-win64";
    private static final String PREVIOUS_SHA256 = "8d31e162f1616e37aab3fa2db991b97e1b8dbeb1c8465fd81a81be16ff91b328";
    private static final int MAX_DOWNLOAD = 256 * 1024 * 1024;
    private static final int MAX_UNPACKED = 768 * 1024 * 1024;

    public record Installed(String ffmpeg, String ffprobe) {}

    record Build(String id, URI download, String sha256, boolean windows) {
        String exe(String name) {
            return windows ? name + ".exe" : name;
        }

        String folder() {
            return VERSION + "-" + id;
        }
    }

    private static Build build(String id, String sha256, boolean windows) {
        return new Build(id, URI.create(RELEASE_BASE + id + ".zip"), sha256, windows);
    }

    private DiscTools() {
    }

    @Nullable
    static Build buildFor(String osName, String osArch) {
        String os = osName.toLowerCase(Locale.ROOT), arch = osArch.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
        boolean arm64 = arch.equals("aarch64") || arch.equals("arm64");
        if (os.startsWith("windows")) {
            // Windows on ARM runs the x64 build too (Windows 11 emulates it).
            return x64 || arm64 ? BUILDS.get("win64") : null;
        }
        if (os.startsWith("linux")) {
            return x64 ? BUILDS.get("linux-x86_64") : arm64 ? BUILDS.get("linux-aarch64") : null;
        }
        if (os.startsWith("mac")) {
            return x64 ? BUILDS.get("macos-x86_64") : arm64 ? BUILDS.get("macos-aarch64") : null;
        }
        return null;
    }

    public static Installed ensure(Path directory, String ffmpeg, String ffprobe, Runnable downloading) throws IOException {
        boolean autoFfmpeg = automatic(directory, ffmpeg, "ffmpeg"), autoFfprobe = automatic(directory, ffprobe, "ffprobe");
        if (!autoFfmpeg && !autoFfprobe) {
            return new Installed(ffmpeg, ffprobe);
        }
        Build build = buildFor(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        if (build == null) {
            return new Installed(autoFfmpeg ? "ffmpeg" : ffmpeg, autoFfprobe ? "ffprobe" : ffprobe);
        }
        Path installed = install(directory, build, downloading);
        return new Installed(autoFfmpeg ? installed.resolve(build.exe("ffmpeg")).toString() : ffmpeg,
                autoFfprobe ? installed.resolve(build.exe("ffprobe")).toString() : ffprobe);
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
        return install(directory, new Build("win64", download, checksum, true), downloading);
    }

    static synchronized Path install(Path directory, Build build, Runnable downloading) throws IOException {
        Files.createDirectories(directory);
        Path target = directory.resolve(build.folder());
        try (var channel = FileChannel.open(directory.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            if (ready(target, build)) {
                removePrevious(directory);
                return target;
            }
            downloading.run();
            Path staging = Files.createTempDirectory(directory, "ffmpeg-");
            try {
                Path archive = staging.resolve("download.part");
                download(build.download(), archive, build.sha256());
                unpack(archive, staging, build);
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

    private static boolean ready(Path directory, Build build) {
        Path marker = directory.resolve(".complete");
        try {
            if (Files.size(marker) > 8192) {
                return false;
            }
            List<String> files = Files.readAllLines(marker);
            Path ffmpeg = directory.resolve(build.exe("ffmpeg"));
            Path ffprobe = directory.resolve(build.exe("ffprobe"));
            if (files.isEmpty() || !files.get(0).equals(build.sha256())
                    || !Files.isRegularFile(ffmpeg) || !Files.isRegularFile(ffprobe)) {
                return false;
            }
            for (String line : files.subList(1, files.size())) {
                String[] parts = line.split("\t");
                if (parts.length != 2 || !parts[0].matches("[a-zA-Z0-9_.+-]+")
                        || Files.size(directory.resolve(parts[0])) != Long.parseLong(parts[1])) {
                    return false;
                }
            }
            if (!build.windows()) {
                ffmpeg.toFile().setExecutable(true);
                ffprobe.toFile().setExecutable(true);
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

    private static void unpack(Path archive, Path directory, Build build) throws IOException {
        String pattern = build.windows()
                ? "bin/(ffmpeg\\.exe|ffprobe\\.exe|[a-zA-Z0-9_+-]+\\.dll)|LICENSE|README\\.txt"
                : "bin/(ffmpeg|ffprobe|[a-zA-Z0-9_.+-]+\\.(so(\\.[0-9]+)*|dylib))|LICENSE|README\\.txt";
        List<String> files = new ArrayList<>(List.of(build.sha256()));
        Path root = directory.toAbsolutePath().normalize();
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
                if (name.contains("..") || !name.matches(pattern)) {
                    continue;
                }
                Path file = directory.resolve(name.substring(name.lastIndexOf('/') + 1)).toAbsolutePath().normalize();
                if (!file.startsWith(root)) {
                    continue;
                }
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
                if (!build.windows() && name.startsWith("bin/")) {
                    file.toFile().setExecutable(true);
                }
                files.add(file.getFileName() + "\t" + Files.size(file));
            }
        }
        for (String name : List.of(build.exe("ffmpeg"), build.exe("ffprobe"), "LICENSE", "README.txt")) {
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
