package org.haruyq.createmediasystems.items.launcher;

import static org.junit.jupiter.api.Assertions.*;
import org.haruyq.createmediasystems.client.mesh.CellLight;
import org.junit.jupiter.api.Test;

class CellLightingTest {
    @Test void depletionTurnsOffEmissionAndDistanceBoundsItsReach() {
        assertEquals(0, CellLighting.strength(0));
        assertEquals(0, CellLighting.strength(-1));
        assertEquals(1, CellLighting.strength(1));
        assertTrue(CellLighting.strength(.01f) > 0);
        assertEquals(0, CellLight.falloff(18, 18));
        assertEquals(0, CellLight.falloff(30, 18));
        assertTrue(CellLight.falloff(2, 18) > CellLight.falloff(10, 18));
    }
}
