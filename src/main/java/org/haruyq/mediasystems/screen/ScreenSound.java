package org.haruyq.mediasystems.screen;

import org.haruyq.mediasystems.platform.MsThreads;

import org.haruyq.mediasystems.platform.MsMath;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import org.haruyq.mediasystems.client.ClientConfig;
import org.haruyq.mediasystems.client.ClientFiles;
import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

/**
 * A screen share's sound: cms-screen-audio (tools/screen-audio) takes each source — an app's (its process tree),
 * the whole PC's excluding this game, or a microphone — as 16-bit 48 kHz stereo, and mixes them into 10 ms chunks.
 */
final class ScreenSound implements AutoCloseable {
    /** Built by tools/screen-audio/build*.sh. */
    private static final String BUNDLED_DIR = "/media_systems/screen-audio/";
    /** 10 ms of 48 kHz stereo, 16-bit. */
    static final int CHUNK = 480 * 4;
    /** Chunks a source may get ahead of the mix before its oldest go: its clock and ours drift apart. */
    private static final int MAX_QUEUED = 6;

    /** A microphone or other capture device, as the exe lists it. */
    record Device(String id, String name) {
    }

    private final List<Process> processes = new ArrayList<>();
    private final List<ArrayDeque<byte[]>> queues = new ArrayList<>();
    /** How loud the mix goes out, in percent: 100 as heard, up to 200. */
    private final IntSupplier volume;
    private final ScheduledExecutorService mixer = Executors.newSingleThreadScheduledExecutor(
            MsThreads.daemonFactory("CMS screen sound"));
    /** The loudest sample of the last chunk, 0..1, for the preview's meter. */
    volatile float level;

    /**
     * Each of {@code sources} (the exe's arguments, as {@code include <pid>}) mixed into {@code out} every 10 ms, at
     * {@code volume} percent.
     */
    ScreenSound(Path exe, List<List<String>> sources, IntSupplier volume, Consumer<byte[]> out) throws IOException {
        this.volume = volume;
        try {
            for (List<String> source : sources) {
                List<String> command = new ArrayList<>(List.of(exe.toString()));
                command.addAll(source);
                Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.PIPE).start();
                ArrayDeque<byte[]> queue = new ArrayDeque<>();
                processes.add(process);
                queues.add(queue);
                MsThreads.startDaemon("CMS screen sound source", () -> read(process, queue));
            }
        } catch (IOException failed) {
            close();
            throw failed;
        }
        mixer.scheduleAtFixedRate(() -> out.accept(mix()), 10, 10, TimeUnit.MILLISECONDS);
    }

    private static void read(Process process, ArrayDeque<byte[]> queue) {
        try (InputStream in = process.getInputStream()) {
            while (true) {
                byte[] chunk = in.readNBytes(CHUNK);
                if (chunk.length < CHUNK) {
                    break;
                }
                synchronized (queue) {
                    queue.addLast(chunk);
                    while (queue.size() > MAX_QUEUED) {
                        queue.removeFirst();
                    }
                }
            }
            String why = new String(process.getErrorStream().readNBytes(512), StandardCharsets.UTF_8).trim();
            if (!why.isEmpty()) {
                LogUtils.getLogger().warn("Screen share sound source stopped: {}", why);
            }
        } catch (IOException closed) {
            // stopped
        }
    }

    private byte[] mix() {
        int[] sum = new int[CHUNK / 2];
        for (ArrayDeque<byte[]> queue : queues) {
            byte[] chunk;
            synchronized (queue) {
                chunk = queue.pollFirst();
            }
            if (chunk != null) {
                for (int i = 0; i < sum.length; i++) {
                    sum[i] += (short) (chunk[i * 2] & 0xff | chunk[i * 2 + 1] << 8);
                }
            }
        }
        byte[] out = new byte[CHUNK];
        int peak = 0;
        int gain = volume.getAsInt();
        for (int i = 0; i < sum.length; i++) {
            int sample = MsMath.clamp(sum[i] * gain / 100, Short.MIN_VALUE, Short.MAX_VALUE);
            peak = Math.max(peak, Math.abs(sample));
            out[i * 2] = (byte) sample;
            out[i * 2 + 1] = (byte) (sample >> 8);
        }
        level = peak / 32768f;
        return out;
    }

    @Override
    public void close() {
        mixer.shutdownNow();
        // Closing its input ends the exe (it reads stdin for this); killing it is the fallback.
        for (Process process : processes) {
            try {
                process.getOutputStream().close();
            } catch (IOException ignored) {
            }
            process.destroy();
        }
    }

    /** The capture devices the exe lists (microphones and the like); none if it can't. */
    static List<Device> devices(Path exe) {
        List<Device> devices = new ArrayList<>();
        try {
            Process list = new ProcessBuilder(exe.toString(), "list").redirectErrorStream(true).start();
            list.getOutputStream().close();
            String text = new String(list.getInputStream().readNBytes(64 * 1024), StandardCharsets.UTF_8);
            if (list.waitFor(5, TimeUnit.SECONDS) && list.exitValue() == 0) {
                for (String line : text.split("\r?\n")) {
                    String[] parts = line.split("\t", 2);
                    if (parts.length == 2) {
                        devices.add(new Device(parts[0], parts[1]));
                    }
                }
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not list capture devices: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return devices;
    }

    /** Resolves the owner PID of a Linux X11 or macOS window via the bundled helper; 0 if unavailable. */
    static int windowPid(Path exe, long windowId) {
        if (windowId == 0) {
            return 0;
        }
        try {
            Process proc = new ProcessBuilder(exe.toString(), "window-pid", Long.toUnsignedString(windowId))
                    .redirectErrorStream(true).start();
            proc.getOutputStream().close();
            String text = new String(proc.getInputStream().readNBytes(256), StandardCharsets.UTF_8).trim();
            if (proc.waitFor(2, TimeUnit.SECONDS) && proc.exitValue() == 0 && !text.isEmpty()) {
                return Integer.parseInt(text);
            }
        } catch (IOException | NumberFormatException ignored) {
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return 0;
    }

    /** Platform key for the bundled screen-audio helper; null if this OS/arch has no bundled build. */
    @Nullable
    static String platform(String osName, String osArch) {
        String os = osName.toLowerCase(Locale.ROOT), arch = osArch.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
        boolean arm64 = arch.equals("aarch64") || arch.equals("arm64");
        if (os.startsWith("windows")) {
            // Windows on ARM runs the x64 helper transparently under emulation.
            return x64 || arm64 ? "windows-x86_64" : null;
        }
        if (os.startsWith("linux")) {
            return x64 ? "linux-x86_64" : arm64 ? "linux-aarch64" : null;
        }
        if (os.startsWith("mac")) {
            return x64 ? "macos-x86_64" : arm64 ? "macos-aarch64" : null;
        }
        return null;
    }

    static boolean supported() {
        return platform(System.getProperty("os.name", ""), System.getProperty("os.arch", "")) != null;
    }

    static String binaryName(String platform) {
        return "windows-x86_64".equals(platform) ? "cms-screen-audio.exe" : "cms-screen-audio-" + platform;
    }

    static String resourcePath(String platform) {
        return BUNDLED_DIR + binaryName(platform);
    }

    /** The helper binary: the configured path, else the one in this mod's jar, written out when missing or changed. Off the game thread. */
    static synchronized Path exe() throws IOException {
        String configured = ClientConfig.SCREEN_AUDIO_PATH.get();
        if (!configured.isBlank()) {
            return Path.of(configured);
        }
        String os = System.getProperty("os.name", ""), arch = System.getProperty("os.arch", "");
        String platform = platform(os, arch);
        if (platform == null) {
            throw new IOException("No bundled screen sound helper for " + os + " on " + arch);
        }
        String resource = resourcePath(platform);
        byte[] bundled;
        try (InputStream in = ScreenSound.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("The screen sound helper is missing from the mod (" + resource + ")");
            }
            bundled = in.readAllBytes();
        }
        Path exe = ClientFiles.DIR.resolve("screen-audio").resolve(binaryName(platform));
        if (Files.isRegularFile(exe) && Arrays.equals(bundled, Files.readAllBytes(exe))) {
            exe.toFile().setExecutable(true);
            return exe;
        }
        Files.createDirectories(exe.getParent());
        Path part = Files.createTempFile(exe.getParent(), "cms-screen-audio", ".part");
        try {
            Files.write(part, bundled);
            part.toFile().setExecutable(true);
            Files.move(part, exe, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part);
        }
        return exe;
    }
}
