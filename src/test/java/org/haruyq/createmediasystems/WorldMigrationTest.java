package org.haruyq.createmediasystems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.haruyq.createmediasystems.amp.AmpRegistry;
import org.haruyq.createmediasystems.amp.AmpState;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.stream.TitleCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * Verifies automatic world, title cache, advancement, client directory, and embedded ResourceLocation migration
 * from legacy mod IDs ({@code create_media_systems} and {@code disksb}) to {@code media_systems}.
 */
class WorldMigrationTest {

    @Test
    void migratesSavedDataAndTitleCacheDbAcrossDimensionsAndRespectsPriority(@TempDir Path world) throws Exception {
        Path overworldData = Files.createDirectories(world.resolve("data"));
        Path netherData = Files.createDirectories(world.resolve("dimensions/minecraft/the_nether/data"));

        // Overworld SavedData from create_media_systems (1.x) and an older disksb (0.x) duplicate
        Files.writeString(overworldData.resolve("create_media_systems_broadcasts.dat"), "new-broadcasts");
        Files.writeString(overworldData.resolve("disksb_broadcasts.dat"), "old-broadcasts");
        Files.writeString(overworldData.resolve("create_media_systems_radio.dat"), "radio-data");
        Files.writeString(overworldData.resolve("create_media_systems_pedal_network.dat"), "pedal-net");
        Files.writeString(overworldData.resolve("disksb_sources.dat"), "disksb-sources");

        // Nether dimension SavedData
        Files.writeString(netherData.resolve("create_media_systems_sources.dat"), "nether-sources");

        // Real SQLite TitleCache DB written under legacy filename
        Path legacyDb = overworldData.resolve("create_media_systems_titles.db");
        try (TitleCache.Store store = new TitleCache.Store(legacyDb, 100)) {
            store.put("https://youtu.be/abc123", "Legacy Track Title", 215.5);
        }

        WorldMigration.migrateWorld(world);

        // create_media_systems beats disksb
        assertEquals("new-broadcasts", Files.readString(overworldData.resolve("media_systems_broadcasts.dat")));
        assertEquals("radio-data", Files.readString(overworldData.resolve("media_systems_radio.dat")));
        assertEquals("pedal-net", Files.readString(overworldData.resolve("media_systems_pedal_network.dat")));
        // disksb-only data also migrates
        assertEquals("disksb-sources", Files.readString(overworldData.resolve("media_systems_sources.dat")));
        // Dimension data migrates
        assertEquals("nether-sources", Files.readString(netherData.resolve("media_systems_sources.dat")));
        assertFalse(Files.exists(netherData.resolve("create_media_systems_sources.dat")));

        // Migrated SQLite TitleCache opens and returns the exact pre-migration record
        Path migratedDb = overworldData.resolve("media_systems_titles.db");
        assertTrue(Files.exists(migratedDb));
        assertFalse(Files.exists(legacyDb));
        try (TitleCache.Store migrated = new TitleCache.Store(migratedDb, 100)) {
            Optional<TitleCache.Entry> entry = migrated.get("https://youtu.be/abc123");
            assertTrue(entry.isPresent());
            assertEquals("Legacy Track Title", entry.get().title());
            assertEquals(215.5, entry.get().duration());
        }

        // Idempotent: existing media_systems files are never overwritten by stale legacy copies
        Files.writeString(overworldData.resolve("media_systems_radio.dat"), "updated-radio");
        Files.writeString(overworldData.resolve("create_media_systems_radio.dat"), "stale-radio");
        WorldMigration.migrateWorld(world);
        assertEquals("updated-radio", Files.readString(overworldData.resolve("media_systems_radio.dat")));
    }

    @Test
    void migratesPlayerAdvancementFilesIdempotently(@TempDir Path world) throws Exception {
        Path advDir = Files.createDirectories(world.resolve("advancements"));
        Path playerJson = advDir.resolve("00000000-0000-0000-0000-000000000001.json");
        Files.writeString(playerJson, """
                {
                  "minecraft:story/root": {
                    "criteria": { "crafting_table": "2026-01-01 00:00:00 +0000" },
                    "done": true
                  },
                  "create_media_systems:root": {
                    "criteria": { "disc": "2026-05-01 12:00:00 +0000" },
                    "done": true
                  },
                  "create_media_systems:play_piano": {
                    "criteria": { "play_piano": "2026-05-02 12:00:00 +0000" },
                    "done": true
                  },
                  "disksb:legacy_adv": {
                    "criteria": { "old": "2025-01-01 00:00:00 +0000" },
                    "done": true
                  },
                  "other_mod:keep_me": {
                    "criteria": { "x": "2026-01-01 00:00:00 +0000" },
                    "done": false
                  },
                  "DataVersion": 3955
                }
                """);

        assertTrue(WorldMigration.migrateAdvancementFile(playerJson));

        JsonObject migrated = JsonParser.parseString(Files.readString(playerJson)).getAsJsonObject();
        assertTrue(migrated.has("minecraft:story/root"));
        assertTrue(migrated.has("other_mod:keep_me"));
        assertEquals(3955, migrated.get("DataVersion").getAsInt());

        assertTrue(migrated.has("media_systems:root"));
        assertTrue(migrated.getAsJsonObject("media_systems:root").get("done").getAsBoolean());
        assertTrue(migrated.has("media_systems:play_piano"));
        assertTrue(migrated.has("media_systems:legacy_adv"));
        assertFalse(migrated.has("create_media_systems:root"));
        assertFalse(migrated.has("create_media_systems:play_piano"));
        assertFalse(migrated.has("disksb:legacy_adv"));

        // Second run is a clean no-op
        assertFalse(WorldMigration.migrateAdvancementFile(playerJson));
    }

    @Test
    void migratesClientDataCacheAndSoundfontDirectories(@TempDir Path root) throws Exception {
        Path gameDir = Files.createDirectories(root.resolve("game"));
        Path configDir = Files.createDirectories(root.resolve("config"));

        Files.createDirectories(gameDir.resolve("create_media_systems/tools"));
        Files.writeString(gameDir.resolve("create_media_systems/keyboard-tones.json"), "{\"recent\":[]}");
        Files.createDirectories(gameDir.resolve("create_media_systems-cache"));
        Files.writeString(gameDir.resolve("create_media_systems-cache/track.opus"), "audio");
        Files.createDirectories(gameDir.resolve("create_media_systems-video-cache"));
        Files.writeString(gameDir.resolve("create_media_systems-video-cache/clip.mp4"), "video");
        Files.createDirectories(configDir.resolve("create_media_systems/soundfonts"));
        Files.writeString(configDir.resolve("create_media_systems/soundfonts/piano.sf2"), "sf2");

        WorldMigration.migrateClientDirectories(gameDir, configDir);

        assertEquals("{\"recent\":[]}", Files.readString(gameDir.resolve("media_systems/keyboard-tones.json")));
        assertEquals("audio", Files.readString(gameDir.resolve("media_systems-cache/track.opus")));
        assertEquals("video", Files.readString(gameDir.resolve("media_systems-video-cache/clip.mp4")));
        assertEquals("sf2", Files.readString(configDir.resolve("media_systems/soundfonts/piano.sf2")));
        assertFalse(Files.exists(gameDir.resolve("create_media_systems")));
        assertFalse(Files.exists(configDir.resolve("create_media_systems")));
    }

    @Test
    void normalizesLegacyPedalAndAmpIdsInNbtAndCodecs() {
        ResourceLocation legacyMt2 = ResourceLocation.fromNamespaceAndPath("create_media_systems", "boss_mt_2");
        ResourceLocation disksbChorus = ResourceLocation.fromNamespaceAndPath("disksb", "auto_chorus_pedal");
        ResourceLocation legacyJcm = ResourceLocation.fromNamespaceAndPath("create_media_systems", "marshall_jcm800");

        assertNotNull(PedalRegistry.get(legacyMt2));
        assertEquals(PedalRegistry.METAL_ZONE_ID, PedalRegistry.get(legacyMt2).id);
        assertNotNull(PedalRegistry.get(disksbChorus));
        assertEquals(PedalRegistry.CHORUS_ID, PedalRegistry.get(disksbChorus).id);
        assertNotNull(AmpRegistry.get(legacyJcm));
        assertEquals(AmpRegistry.MARSHALL_JCM800_ID, AmpRegistry.get(legacyJcm).id);

        // PedalState NBT round-trip from legacy create_media_systems:boss_mt_2
        CompoundTag pedalTag = new CompoundTag();
        pedalTag.putString("Id", "create_media_systems:boss_mt_2");
        pedalTag.putBoolean("Enabled", true);
        pedalTag.putIntArray("Controls", new int[] {72, 40, 60, 55, 65, 91});
        PedalState loadedPedal = PedalState.load(pedalTag, PedalRegistry.METAL_ZONE_ID);
        assertEquals(PedalRegistry.METAL_ZONE_ID, loadedPedal.pedalId());
        assertEquals(72, loadedPedal.value(0));
        assertEquals(91, loadedPedal.value(5));

        // PedalState Codec deserialization from legacy DataComponent JSON
        JsonObject pedalJson = JsonParser.parseString("""
                {"id": "create_media_systems:overdrive_pedal", "enabled": false, "controls": [80, 45, 75]}
                """).getAsJsonObject();
        PedalState decodedPedal = PedalState.CODEC.parse(JsonOps.INSTANCE, pedalJson).getOrThrow();
        assertEquals(PedalRegistry.OVERDRIVE_ID, decodedPedal.pedalId());
        assertFalse(decodedPedal.enabled());
        assertEquals(80, decodedPedal.value(0));

        // PedalboardContents carrying legacy mounted pedals
        CompoundTag boardTag = new CompoundTag();
        boardTag.putString("Finish", BoardSize.Finish.SLATTED_SILVER.getSerializedName());
        var list = new net.minecraft.nbt.ListTag();
        CompoundTag mounted = new CompoundTag();
        mounted.putInt("Unit", 1);
        mounted.putFloat("U", 12f);
        mounted.putFloat("V", 8f);
        mounted.putFloat("Yaw", 15f);
        mounted.putInt("Layer", 0);
        mounted.put("State", pedalTag);
        list.add(mounted);
        boardTag.put("Pedals", list);
        PedalboardContents contents = PedalboardContents.load(boardTag);
        assertEquals(1, contents.pedals().size());
        assertEquals(PedalRegistry.METAL_ZONE_ID, contents.pedals().getFirst().state().pedalId());
        assertEquals(91, contents.pedals().getFirst().state().value(5));

        // AmpState NBT & Codec from legacy create_media_systems:marshall_jcm800
        CompoundTag ampTag = new CompoundTag();
        ampTag.putString("Id", "create_media_systems:marshall_jcm800");
        ampTag.putIntArray("Values", new int[] {1, 1, 60, 70, 80, 65, 75, 90});
        AmpState loadedAmp = AmpState.load(ampTag, AmpRegistry.MARSHALL_JCM800_ID);
        assertEquals(AmpRegistry.MARSHALL_JCM800_ID, loadedAmp.ampId());
        assertEquals(90, loadedAmp.value(7));

        JsonObject ampJson = JsonParser.parseString("""
                {"id": "create_media_systems:roland_jc_120", "values": [1, 62, 55]}
                """).getAsJsonObject();
        AmpState decodedAmp = AmpState.CODEC.parse(JsonOps.INSTANCE, ampJson).getOrThrow();
        assertEquals(AmpRegistry.ROLAND_JC_120_ID, decodedAmp.ampId());
        assertEquals(62, decodedAmp.value(1));

        // Unrelated namespaces stay untouched
        ResourceLocation vanilla = ResourceLocation.withDefaultNamespace("stone");
        assertEquals(vanilla, CreateMediaSystems.normalizeId(vanilla));
        assertEquals(List.of("create_media_systems", "disksb"), CreateMediaSystems.LEGACY_IDS);
    }
}
