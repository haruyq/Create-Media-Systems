package org.haruyq.createmediasystems;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/**
 * Automatic migration from legacy mod IDs ({@code create_media_systems} and {@code disksb}) to {@code media_systems}:
 * <ul>
 *   <li>World SavedData files and SQLite title cache ({@code <world>/**&#47;data/{legacy}_*})</li>
 *   <li>Player advancement JSON files ({@code <world>/advancements/*.json})</li>
 *   <li>Client data, cache, and SoundFont directories</li>
 * </ul>
 * Registry entries (blocks, items, block entities, entities, data components, attachments, sounds, etc.) are migrated
 * via NeoForge registry aliases registered in {@link CreateMediaSystems#register}.
 */
public final class WorldMigration {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private WorldMigration() {
    }

    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        migrateWorld(event.getServer().getWorldPath(LevelResource.ROOT));
    }

    /** Migrates all world-scoped files (SavedData, TitleCache DB, and player advancements) in-place and idempotently. */
    public static void migrateWorld(Path worldRoot) {
        if (worldRoot == null || !Files.isDirectory(worldRoot)) {
            return;
        }
        migrateSavedData(worldRoot);
        migrateAdvancements(worldRoot.resolve("advancements"));
    }

    /**
     * Renames {@code data/<legacy>_*} files (including {@code .dat} SavedData and {@code _titles.db*} SQLite caches)
     * across the overworld and all dimensions, in newest-first legacy priority order without clobbering existing targets.
     */
    public static void migrateSavedData(Path worldRoot) {
        for (String legacyId : CreateMediaSystems.LEGACY_IDS) {
            String prefix = legacyId + "_";
            // A dimension's data is at most <world>/dimensions/<namespace>/<path>/data/<name>.dat.
            try (Stream<Path> files = Files.walk(worldRoot, 5)) {
                List<Path> candidates = files
                        .filter(Files::isRegularFile)
                        .filter(f -> f.getParent() != null
                                && "data".equals(f.getParent().getFileName().toString())
                                && f.getFileName().toString().startsWith(prefix))
                        .toList();
                for (Path file : candidates) {
                    String suffix = file.getFileName().toString().substring(prefix.length());
                    Path renamed = file.resolveSibling(CreateMediaSystems.MOD_ID + "_" + suffix);
                    if (!Files.exists(renamed)) {
                        Files.move(file, renamed);
                    }
                }
            } catch (IOException | UncheckedIOException e) {
                LogUtils.getLogger().warn("Could not migrate world saved data from '{}' to '{}'",
                        legacyId, CreateMediaSystems.MOD_ID, e);
            }
        }
    }

    /** Rewrites top-level advancement keys from legacy namespaces to {@code media_systems:} in all player advancement JSONs. */
    public static void migrateAdvancements(Path advancementsDir) {
        if (!Files.isDirectory(advancementsDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(advancementsDir)) {
            for (Path file : files.filter(f -> Files.isRegularFile(f) && f.getFileName().toString().endsWith(".json")).toList()) {
                migrateAdvancementFile(file);
            }
        } catch (IOException | UncheckedIOException e) {
            LogUtils.getLogger().warn("Could not scan world advancements directory for migration", e);
        }
    }

    public static boolean migrateAdvancementFile(Path file) {
        try {
            String raw = Files.readString(file);
            JsonElement parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                return false;
            }
            JsonObject obj = parsed.getAsJsonObject();
            List<Map.Entry<String, JsonElement>> legacyEntries = new ArrayList<>();
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                if (hasLegacyPrefix(entry.getKey())) {
                    legacyEntries.add(Map.entry(entry.getKey(), entry.getValue()));
                }
            }
            if (legacyEntries.isEmpty()) {
                return false;
            }
            // Process newest legacy namespace first so create_media_systems beats disksb if both exist.
            for (String legacyId : CreateMediaSystems.LEGACY_IDS) {
                String prefix = legacyId + ":";
                for (Map.Entry<String, JsonElement> entry : legacyEntries) {
                    String key = entry.getKey();
                    if (!key.startsWith(prefix)) {
                        continue;
                    }
                    String targetKey = CreateMediaSystems.MOD_ID + ":" + key.substring(prefix.length());
                    if (!obj.has(targetKey)) {
                        obj.add(targetKey, entry.getValue());
                    }
                    obj.remove(key);
                }
            }
            Path tmp = file.resolveSibling(file.getFileName().toString() + ".migrating");
            Files.writeString(tmp, GSON.toJson(obj));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            LogUtils.getLogger().warn("Could not migrate advancement file {}", file.getFileName(), e);
            return false;
        }
    }

    private static boolean hasLegacyPrefix(String key) {
        for (String legacyId : CreateMediaSystems.LEGACY_IDS) {
            if (key.startsWith(legacyId + ":")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Moves legacy client data/cache/soundfont folders into the {@code media_systems} paths when the new path does not
     * exist yet, preserving downloaded tools, VLC, caches, MIDI mappings, and custom SoundFonts.
     */
    public static void migrateClientDirectories(Path gameDir, Path configDir) {
        for (String legacyId : CreateMediaSystems.LEGACY_IDS) {
            moveIfMissing(gameDir.resolve(legacyId), gameDir.resolve(CreateMediaSystems.MOD_ID));
            moveIfMissing(gameDir.resolve(legacyId + "-cache"), gameDir.resolve(CreateMediaSystems.MOD_ID + "-cache"));
            moveIfMissing(gameDir.resolve(legacyId + "-video-cache"), gameDir.resolve(CreateMediaSystems.MOD_ID + "-video-cache"));
            moveIfMissing(configDir.resolve(legacyId), configDir.resolve(CreateMediaSystems.MOD_ID));
        }
    }

    private static void moveIfMissing(Path source, Path target) {
        if (!Files.exists(source) || Files.exists(target)) {
            return;
        }
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Files.move(source, target);
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not move legacy directory {} to {}", source, target, e);
        }
    }
}
