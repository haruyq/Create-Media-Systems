package org.haruyq.mediasystems.lighting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.Vec3;

class LightingAddonApiTest {
    @Test
    void aClipKeepsItsSourcesSide() {
        Vec3 source = new Vec3(0, 10, 0);
        // A floor under the source, its normal given pointing down: turned to face the source.
        LightingBeams.Clip floor = LightingBeams.Clip.toward(Vec3.ZERO, new Vec3(0, -1, 0), source);
        assertTrue(floor.normal().distanceTo(new Vec3(0, 1, 0)) < 1e-9);
        assertTrue(floor.distance(source) > 0);
        assertTrue(floor.distance(new Vec3(0, -1, 0)) < 0);
    }

    @Test
    void familiesAreNamedForPlayers() throws IOException {
        String key = ((TranslatableContents) StageLightBlock.familyName(StageLightBlock.Entity.DEFAULT_FAMILY)
                .getContents()).getKey();
        Path langDir;
        try {
            langDir = Path.of(LightingAddonApiTest.class.getResource("/assets/media_systems/lang/en_us.json").toURI())
                    .getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        List<Path> langFiles;
        try (Stream<Path> stream = Files.list(langDir)) {
            langFiles = stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(langFiles.size() >= 2, "expected at least en_us and ja_jp language files");
        for (Path langFile : langFiles) {
            String language = langFile.getFileName().toString().replaceFirst("\\.json$", "");
            try (Reader reader = Files.newBufferedReader(langFile, StandardCharsets.UTF_8)) {
                assertTrue(JsonParser.parseReader(reader).getAsJsonObject().has(key),
                        language + " names the mod's own family");
            }
        }
        assertEquals("some_mod", StageLightBlock.familyName("some_mod").getString());
        StageLightBlock.nameFamily("some_mod", Component.literal("Some lamps"));
        assertEquals("Some lamps", StageLightBlock.familyName("some_mod").getString());
    }
}
