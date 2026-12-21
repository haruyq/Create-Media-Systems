package org.haruyq.createmediasystems.amp.nam;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Thread-safe loader and cache for both built-in bundled {@code .nam} / {@code .wav} IR assets
 * and user-supplied external files in {@code config/create_media_systems/nam/} and {@code ir/}.
 * <p>
 * Identifiers follow two forms:
 * <ul>
 *   <li>{@code builtin:<name>} (e.g. {@code builtin:jcm800_2203}) -> classpath {@code /assets/create_media_systems/nam/<name>.nam}</li>
 *   <li>{@code user:<filename>} (e.g. {@code user:my_tone3000_amp.nam}) -> {@code config/create_media_systems/nam/<filename>}</li>
 * </ul>
 */
public final class NamAssetLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String BUILTIN_PREFIX = "builtin:";
    public static final String USER_PREFIX = "user:";
    private static final long MAX_FILE_BYTES = 16L * 1024L * 1024L; // 16 MB safety cap

    private static volatile Path configRoot = Path.of("config", CreateMediaSystems.MOD_ID);
    private static final Map<String, NamModel> NAM_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, float[]> IR_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> FAILED_KEYS = new ConcurrentHashMap<>();

    private NamAssetLibrary() {
    }

    public static void setConfigRoot(Path root) {
        configRoot = root;
        clearCaches();
    }

    public static Path userNamDir() {
        return configRoot.resolve("nam");
    }

    public static Path userIrDir() {
        return configRoot.resolve("ir");
    }

    public static void ensureUserDirectories() {
        try {
            Files.createDirectories(userNamDir());
            Files.createDirectories(userIrDir());
        } catch (IOException e) {
            LOGGER.warn("Could not create NAM/IR config directories", e);
        }
    }

    public static void clearCaches() {
        NAM_CACHE.clear();
        IR_CACHE.clear();
        FAILED_KEYS.clear();
    }

    /** Lists all user-dropped {@code .nam} identifiers ({@code user:<filename>}) sorted alphabetically. */
    public static List<String> listUserNamModels() {
        return listUserFiles(userNamDir(), ".nam");
    }

    /** Lists all user-dropped {@code .wav} IR identifiers ({@code user:<filename>}) sorted alphabetically. */
    public static List<String> listUserIrFiles() {
        return listUserFiles(userIrDir(), ".wav");
    }

    private static List<String> listUserFiles(Path dir, String ext) {
        ensureUserDirectories();
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(ext))
                    .sorted(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)))
                    .forEach(name -> out.add(USER_PREFIX + name));
        } catch (IOException e) {
            LOGGER.warn("Failed to list user files in {}", dir, e);
        }
        return out;
    }

    /**
     * Imports a drag-and-dropped {@code .nam} or {@code .wav} file from anywhere on the local machine
     * into {@code config/create_media_systems/nam/} (or {@code ir/}), validates it immediately, and returns
     * its {@code user:<filename>} identifier (or {@code null} if invalid).
     */
    @Nullable
    public static String importExternalFile(Path source) {
        if (source == null || !Files.isRegularFile(source)) return null;
        String fileName = source.getFileName().toString();
        String lower = fileName.toLowerCase(Locale.ROOT);
        boolean isNam = lower.endsWith(".nam");
        boolean isWav = lower.endsWith(".wav");
        if (!isNam && !isWav) return null;

        try {
            if (Files.size(source) > MAX_FILE_BYTES) {
                LOGGER.warn("Rejected oversized file {}: > 16 MB", fileName);
                return null;
            }
            // Validate before copying
            NamModel parsedNam = isNam ? NamLoader.load(source) : null;
            float[] parsedIr = isWav ? WavIrLoader.load(source) : null;

            ensureUserDirectories();
            String safeName = sanitizeFilename(fileName);
            Path targetDir = isNam ? userNamDir() : userIrDir();
            Path dest = targetDir.resolve(safeName);
            Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);

            String key = USER_PREFIX + safeName;
            FAILED_KEYS.remove(key);
            if (parsedNam != null) NAM_CACHE.put(key, parsedNam);
            if (parsedIr != null) IR_CACHE.put(key, parsedIr);
            return key;
        } catch (Exception e) {
            LOGGER.warn("Failed to import {}: {}", fileName, e.getMessage());
            return null;
        }
    }

    @Nullable
    public static NamModel getNam(String key) {
        if (key == null || key.isEmpty()) return null;
        NamModel cached = NAM_CACHE.get(key);
        if (cached != null) return cached;
        if (FAILED_KEYS.containsKey("nam:" + key)) return null;

        try {
            NamModel loaded;
            if (key.startsWith(USER_PREFIX)) {
                Path file = safeResolve(userNamDir(), key.substring(USER_PREFIX.length()));
                if (file == null || !Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
                    FAILED_KEYS.put("nam:" + key, Boolean.TRUE);
                    return null;
                }
                loaded = NamLoader.load(file);
            } else {
                String name = key.startsWith(BUILTIN_PREFIX) ? key.substring(BUILTIN_PREFIX.length()) : key;
                if (!name.endsWith(".nam")) name = name + ".nam";
                String resource = "/assets/" + CreateMediaSystems.MOD_ID + "/nam/" + name;
                try (InputStream in = NamAssetLibrary.class.getResourceAsStream(resource)) {
                    if (in == null) {
                        FAILED_KEYS.put("nam:" + key, Boolean.TRUE);
                        return null;
                    }
                    loaded = NamLoader.load(in);
                }
            }
            NAM_CACHE.put(key, loaded);
            return loaded;
        } catch (Exception e) {
            LOGGER.warn("Failed to load NAM model '{}': {}", key, e.getMessage());
            FAILED_KEYS.put("nam:" + key, Boolean.TRUE);
            return null;
        }
    }

    @Nullable
    public static float[] getIr(String key) {
        if (key == null || key.isEmpty()) return null;
        float[] cached = IR_CACHE.get(key);
        if (cached != null) return cached;
        if (FAILED_KEYS.containsKey("ir:" + key)) return null;

        try {
            float[] loaded;
            if (key.startsWith(USER_PREFIX)) {
                Path file = safeResolve(userIrDir(), key.substring(USER_PREFIX.length()));
                if (file == null || !Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
                    FAILED_KEYS.put("ir:" + key, Boolean.TRUE);
                    return null;
                }
                loaded = WavIrLoader.load(file);
            } else {
                String name = key.startsWith(BUILTIN_PREFIX) ? key.substring(BUILTIN_PREFIX.length()) : key;
                if (!name.endsWith(".wav")) name = name + ".wav";
                String resource = "/assets/" + CreateMediaSystems.MOD_ID + "/ir/" + name;
                try (InputStream in = NamAssetLibrary.class.getResourceAsStream(resource)) {
                    if (in == null) {
                        FAILED_KEYS.put("ir:" + key, Boolean.TRUE);
                        return null;
                    }
                    loaded = WavIrLoader.load(in);
                }
            }
            IR_CACHE.put(key, loaded);
            return loaded;
        } catch (Exception e) {
            LOGGER.warn("Failed to load cabinet IR '{}': {}", key, e.getMessage());
            FAILED_KEYS.put("ir:" + key, Boolean.TRUE);
            return null;
        }
    }

    /** Display-friendly label for a {@code builtin:} or {@code user:} model/IR identifier. */
    public static String displayName(String key) {
        if (key == null || key.isEmpty()) return "Default";
        if (key.startsWith(USER_PREFIX)) {
            String raw = key.substring(USER_PREFIX.length());
            return raw.replaceFirst("(?i)\\.(nam|wav)$", "");
        }
        if (key.startsWith(BUILTIN_PREFIX)) {
            return "Built-in (" + key.substring(BUILTIN_PREFIX.length()) + ")";
        }
        return key;
    }

    @Nullable
    private static Path safeResolve(Path baseDir, String relativeName) {
        if (relativeName.contains("..") || relativeName.contains("/") || relativeName.contains("\\")) {
            return null;
        }
        Path resolved = baseDir.resolve(relativeName).normalize();
        return resolved.startsWith(baseDir.normalize()) ? resolved : null;
    }

    private static String sanitizeFilename(String name) {
        String clean = name.replaceAll("[^A-Za-z0-9._\\- ()]", "_").trim();
        return clean.isEmpty() ? "imported.nam" : clean;
    }
}
