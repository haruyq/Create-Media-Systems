package org.haruyq.mediasystems.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.haruyq.mediasystems.MediaSystems;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.advancements.Advancement;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/**
 * Validates all 55 CMS advancements: valid MC 1.21.1 codec deserialization, tree connectivity to root,
 * existing icons, complete translations across all shipped languages, and exact alignment with {@link CmsEvent}.
 */
class AdvancementsTest {
    private static final String NS = MediaSystems.MOD_ID;
    private static final Path RESOURCES = resources();

    private static Path resources() {
        try {
            return Path.of(AdvancementsTest.class.getResource("/assets/" + NS + "/lang/en_us.json").toURI())
                    .getParent().getParent().getParent().getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void allAdvancementsParseWithCodecAndFormValidTree() throws IOException {
        Path advDir = RESOURCES.resolve("data/" + NS + "/advancement");
        assertTrue(Files.isDirectory(advDir), "advancement directory missing");

        Map<String, JsonObject> files = new HashMap<>();
        try (Stream<Path> stream = Files.list(advDir)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                String id = file.getFileName().toString().replaceFirst("\\.json$", "");
                files.put(id, json(file).getAsJsonObject());
            }
        }

        assertEquals(55, files.size(), "Expected 55 CMS advancements");
        assertTrue(files.containsKey("root"), "root advancement must exist");

        Map<String, String> parents = new HashMap<>();
        Set<String> referencedEvents = new TreeSet<>();
        Set<String> langKeys = new TreeSet<>();
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));

        for (var entry : files.entrySet()) {
            String id = entry.getKey();
            JsonObject obj = entry.getValue();

            // Verify MC 1.21.1 Advancement codec parses cleanly
            var parsed = Advancement.CODEC.parse(ops, obj);
            assertTrue(parsed.isSuccess(),
                    () -> "Advancement " + id + " failed codec parse: " + parsed.error().orElseThrow().message());

            Advancement adv = parsed.getOrThrow();
            assertTrue(adv.display().isPresent(), id + " must have display info");

            // Verify parent relationship
            if ("root".equals(id)) {
                assertFalse(obj.has("parent"), "root must not have a parent");
                assertTrue(obj.getAsJsonObject("display").has("background"), "root must have a background texture");
                String bg = obj.getAsJsonObject("display").get("background").getAsString();
                assertTrue(bg.startsWith(NS + ":"), "background must be in CMS namespace");
                Path bgFile = RESOURCES.resolve("assets/" + NS + "/" + bg.substring(NS.length() + 1));
                assertTrue(Files.exists(bgFile), "background texture missing: " + bg);
            } else {
                assertTrue(obj.has("parent"), id + " must have a parent");
                String parent = obj.get("parent").getAsString();
                assertTrue(parent.startsWith(NS + ":"), id + " parent must be in CMS namespace: " + parent);
                String parentId = parent.substring(NS.length() + 1);
                assertTrue(files.containsKey(parentId), id + " references missing parent: " + parentId);
                parents.put(id, parentId);
            }

            // Verify icon item exists in registry
            JsonObject display = obj.getAsJsonObject("display");
            String iconId = display.getAsJsonObject("icon").get("id").getAsString();
            ResourceLocation iconLoc = ResourceLocation.parse(iconId);
            assertTrue(BuiltInRegistries.ITEM.containsKey(iconLoc), id + " references unknown icon item: " + iconId);
            assertFalse(BuiltInRegistries.ITEM.get(iconLoc) == Items.AIR, id + " icon resolved to AIR: " + iconId);

            // Collect title & description translation keys
            langKeys.add(display.getAsJsonObject("title").get("translate").getAsString());
            langKeys.add(display.getAsJsonObject("description").get("translate").getAsString());

            // Collect cms_event references & verify inventory_changed items exist
            JsonObject criteria = obj.getAsJsonObject("criteria");
            for (var critEntry : criteria.entrySet()) {
                JsonObject crit = critEntry.getValue().getAsJsonObject();
                String trigger = crit.get("trigger").getAsString();
                if ((NS + ":cms_event").equals(trigger)) {
                    String ev = crit.getAsJsonObject("conditions").get("event").getAsString();
                    referencedEvents.add(ev);
                } else if ("minecraft:inventory_changed".equals(trigger)) {
                    for (JsonElement itemEl : crit.getAsJsonObject("conditions").getAsJsonArray("items")) {
                        JsonElement itemsField = itemEl.getAsJsonObject().get("items");
                        if (itemsField.isJsonArray()) {
                            for (JsonElement single : itemsField.getAsJsonArray()) {
                                ResourceLocation itemLoc = ResourceLocation.parse(single.getAsString());
                                assertTrue(BuiltInRegistries.ITEM.containsKey(itemLoc),
                                        id + " references unknown item in criteria: " + single.getAsString());
                            }
                        } else {
                            ResourceLocation itemLoc = ResourceLocation.parse(itemsField.getAsString());
                            assertTrue(BuiltInRegistries.ITEM.containsKey(itemLoc),
                                    id + " references unknown item in criteria: " + itemsField.getAsString());
                        }
                    }
                }
            }
        }

        // Verify every advancement reaches root with no cycles
        for (String id : files.keySet()) {
            Set<String> seen = new HashSet<>();
            String cur = id;
            while (!"root".equals(cur)) {
                assertTrue(seen.add(cur), "Cycle detected in advancement tree at " + cur);
                cur = parents.get(cur);
                assertNotNull(cur, "Broken parent chain from " + id);
            }
        }

        // Verify 1:1 alignment between CmsEvent enum and JSON references
        Set<String> definedEvents = Stream.of(CmsEvent.values()).map(CmsEvent::id)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(definedEvents, referencedEvents,
                "CmsEvent enum and advancement JSON event references must match exactly");

        // Verify every shipped language defines every title and description key
        Path langDir = RESOURCES.resolve("assets/" + NS + "/lang");
        List<String> languages;
        try (Stream<Path> langFiles = Files.list(langDir)) {
            languages = langFiles
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replaceFirst("\\.json$", ""))
                    .sorted()
                    .toList();
        }
        assertTrue(languages.containsAll(List.of("en_us", "ja_jp")), "missing baseline languages: " + languages);
        for (String lang : languages) {
            JsonObject langObj = json(langDir.resolve(lang + ".json")).getAsJsonObject();
            for (String key : langKeys) {
                assertTrue(langObj.has(key), lang + ".json missing translation key: " + key);
                assertFalse(langObj.get(key).getAsString().isBlank(), lang + ".json blank translation key: " + key);
            }
        }
    }

    private static JsonElement json(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(reader);
        }
    }
}
