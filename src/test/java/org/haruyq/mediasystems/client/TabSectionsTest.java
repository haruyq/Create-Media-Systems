package org.haruyq.mediasystems.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.amp.AmpFeature;
import org.haruyq.mediasystems.blocks.component.m700.HifiFeature;
import org.haruyq.mediasystems.items.instrument.InstrumentFeature;
import org.haruyq.mediasystems.mod.MediaSystemsMod;
import org.haruyq.mediasystems.pedalboard.PedalboardFeature;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredHolder;

class TabSectionsTest {
    private static final String NS = MediaSystems.MOD_ID;

    @Test
    void eachSectionStartsOnItsOwnRowUnderABannerRow() {
        // Ten of section a, two of b; "x" is of no section and stays with b.
        List<String> items = new ArrayList<>(Collections.nCopies(10, "a"));
        items.addAll(List.of("b", "x", "b"));

        Map<Integer, String> banners = TabSections.layOut(items, item -> item.equals("x") ? null : item, "");

        assertEquals(Map.of(0, "a", 3, "b"), banners);
        List<String> expected = new ArrayList<>(Collections.nCopies(9, ""));
        expected.addAll(Collections.nCopies(10, "a"));
        expected.addAll(Collections.nCopies(8 + 9, ""));
        expected.addAll(List.of("b", "x", "b"));
        assertEquals(expected, items);
    }

    @Test
    void everySectionHasUniqueItemsBannerSpriteAndTranslations() throws IOException {
        Map<String, List<Supplier<? extends Item>>> sections = MediaSystemsMod.sections();
        Path resources = resources();

        Path langDir = resources.resolve("assets/" + NS + "/lang");
        List<String> languages;
        try (Stream<Path> langFiles = Files.list(langDir)) {
            languages = langFiles
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replaceFirst("\\.json$", ""))
                    .sorted()
                    .toList();
        }
        assertTrue(languages.containsAll(List.of("en_us", "ja_jp")), "missing baseline languages: " + languages);
        Map<String, JsonObject> translationsByLang = new java.util.LinkedHashMap<>();
        for (String lang : languages) {
            translationsByLang.put(lang, json(langDir.resolve(lang + ".json")));
        }

        Set<Item> seen = new HashSet<>();
        for (var entry : sections.entrySet()) {
            String section = entry.getKey();
            assertFalse(entry.getValue().isEmpty(), "section " + section + " is empty");
            Path sprite = resources.resolve("assets/" + NS + "/textures/gui/sprites/tab_section/" + section + ".png");
            assertTrue(Files.exists(sprite), "missing banner sprite for section " + section);
            for (var langEntry : translationsByLang.entrySet()) {
                String key = "itemGroup." + NS + "." + section;
                assertTrue(langEntry.getValue().has(key), langEntry.getKey() + " missing translation " + key);
            }
            for (Supplier<? extends Item> supplier : entry.getValue()) {
                Item item = supplier.get();
                assertTrue(seen.add(item), "item listed in multiple sections: " + item);
            }
        }

        Set<Item> registered = MediaSystems.ITEMS.getEntries().stream()
                .map(DeferredHolder::get)
                .collect(Collectors.toSet());
        assertEquals(registered, seen, "every registered item should belong to a creative tab section");
    }

    @Test
    void guitarsStayInInstrumentsWhileEffectorsAmpsAndCablesHaveDedicatedSections() {
        Map<String, List<Supplier<? extends Item>>> sections = MediaSystemsMod.sections();
        Set<Item> instruments = itemsOf(sections.get("instruments"));
        Set<Item> effectors = itemsOf(sections.get("effectors"));
        Set<Item> cables = itemsOf(sections.get("cables"));
        Set<Item> tools = itemsOf(sections.get("tools"));

        // Guitars stay in Instruments; effectors, pedalboards, amps and cables do not.
        assertTrue(instruments.contains(InstrumentFeature.CORAL_RED.get()));
        assertTrue(instruments.contains(InstrumentFeature.POLAR_WHITE.get()));
        assertTrue(instruments.contains(InstrumentFeature.SUNBURST.get()));
        assertTrue(instruments.contains(InstrumentFeature.BLACK.get()));
        for (var item : PedalboardFeature.PEDAL_ITEMS) {
            assertFalse(instruments.contains(item.get()), "pedal should not be in instruments: " + item.getId());
            assertTrue(effectors.contains(item.get()), "pedal should be in effectors: " + item.getId());
        }
        for (var item : PedalboardFeature.BOARD_ITEMS) {
            assertFalse(instruments.contains(item.get()), "board should not be in instruments: " + item.getId());
            assertTrue(effectors.contains(item.get()), "board should be in effectors: " + item.getId());
        }
        for (var item : AmpFeature.AMP_ITEMS) {
            assertFalse(instruments.contains(item.get()), "amp should not be in instruments: " + item.getId());
            assertTrue(effectors.contains(item.get()), "amp should be in effectors: " + item.getId());
        }

        // All cables (guitar + amp + hi-fi audio cable) live in Cables and nowhere else.
        Set<Item> expectedCables = Set.of(
                PedalboardFeature.SHIELD_CABLE.get(),
                PedalboardFeature.PATCH_CABLE.get(),
                PedalboardFeature.DC_CABLE.get(),
                AmpFeature.SPEAKER_CABLE.get(),
                HifiFeature.HIFI_CABLE.get());
        assertEquals(expectedCables, cables);
        assertFalse(tools.contains(HifiFeature.HIFI_CABLE.get()));
    }

    private static Set<Item> itemsOf(List<Supplier<? extends Item>> list) {
        return list.stream().map(Supplier::get).collect(Collectors.toSet());
    }

    private static Path resources() {
        try {
            return Path.of(TabSectionsTest.class.getResource("/assets/" + NS + "/lang/en_us.json").toURI())
                    .getParent().getParent().getParent().getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject json(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
