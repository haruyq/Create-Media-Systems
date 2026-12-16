package org.haruyq.createmediasystems.lighting.scene;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.haruyq.createmediasystems.api.lighting.client.SceneLights;
import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.Vec3;

class SceneLightsTest {
    @Test
    void specFactoriesClampAndNormalize() {
        SceneLights.Spec area = SceneLights.Spec.areaRect(
                new Vec3(1, 2, 3), new Vec3(2, 0, 0), new Vec3(0, 3, 0), new Vec3(0, 0, 5),
                3.0f, 2.0f, 0xFF112233, 12.0f, 120.0f,
                SceneLights.Mobility.STATIC, true, true);
        assertEquals(SceneLights.Kind.AREA_RECT, area.kind());
        assertEquals(64.0f, area.range(), 1e-4f);
        assertEquals(8.0f, area.strength(), 1e-4f);
        assertEquals(0x112233, area.color());
        assertEquals(1.0, area.direction().length(), 1e-5);
        assertTrue(area.enabled());

        SceneLights.Spec spot = SceneLights.Spec.spot(
                Vec3.ZERO, new Vec3(0, -4, 0), 45f, 0.4f, 0.2f,
                0xFFE4B8, 0.9f, SceneLights.Mobility.STATIONARY, true, false);
        assertEquals(SceneLights.Kind.SPOT, spot.kind());
        assertEquals(1.0f, spot.paramA(), 1e-4f); // tan(45 deg) == 1
        assertEquals(1.0f, spot.range(), 1e-4f); // clamped >= 1

        SceneLights.Spec disabled = spot.withEnabled(false).withColorAndStrength(0x123456, 0.5f);
        assertFalse(disabled.enabled());
        assertEquals(0x123456, disabled.color());
        assertEquals(0.5f, disabled.strength(), 1e-4f);

        SceneLights.Spec strip = SceneLights.Spec.strip(
                new Vec3(0, 0, 0), new Vec3(4, 0, 0), new Vec3(0, -1, 0),
                0.2f, 12f, 0xFFD080, 0.8f, SceneLights.Mobility.STATIC, true, true);
        assertEquals(SceneLights.Kind.STRIP, strip.kind());
        assertEquals(4.0f, strip.paramB(), 1e-4f);
        assertEquals(new Vec3(1, 0, 0), strip.right());
    }

    @Test
    void lightmapAtlasAllocatesAndCoalescesRanges() {
        SceneLightmapAtlas.Range a = SceneLightmapAtlas.allocate(1000);
        SceneLightmapAtlas.Range b = SceneLightmapAtlas.allocate(2000);
        SceneLightmapAtlas.Range c = SceneLightmapAtlas.allocate(3000);
        assertNotNull(a);
        assertNotNull(b);
        assertNotNull(c);
        assertEquals(0, a.start);
        assertEquals(1000, b.start);
        assertEquals(3000, c.start);

        // Free b then a; they must coalesce into [0, 3000).
        SceneLightmapAtlas.free(b);
        SceneLightmapAtlas.free(a);
        SceneLightmapAtlas.Range combined = SceneLightmapAtlas.allocate(2800);
        assertNotNull(combined);
        assertEquals(0, combined.start);
        assertEquals(2800, combined.count);

        SceneLightmapAtlas.free(combined);
        SceneLightmapAtlas.free(c);
    }

    @Test
    void phase3ShadersAreCore150AndVeilSafe() throws IOException {
        String[] shaders = {
                "scene_bake.vsh", "scene_bake.fsh",
                "scene_surface.vsh", "scene_surface.fsh",
                "scene_glossy.vsh", "scene_glossy.fsh",
                "scene_spot_shadow.vsh", "scene_spot_shadow.fsh",
                "display_light.vsh", "display_light.fsh"
        };
        for (String name : shaders) {
            String path = "/assets/create_media_systems/shaders/core/" + name;
            try (InputStream in = SceneLightsTest.class.getResourceAsStream(path)) {
                assertNotNull(in, "Missing shader resource: " + path);
                String src = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(src.startsWith("#version 150"), name + " must start with #version 150");
                assertFalse(src.contains("?"), name + " must not contain ternary '?' (Veil compatibility)");
            }
        }
    }
}
