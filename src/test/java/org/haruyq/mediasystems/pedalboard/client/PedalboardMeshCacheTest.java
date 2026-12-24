package org.haruyq.mediasystems.pedalboard.client;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.Direction;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.junit.jupiter.api.Test;

final class PedalboardMeshCacheTest {
    @Test
    void isPressingMatchesPressTravelAcrossBoundaries() {
        long t0 = 1_000_000_000L;
        assertFalse(PedalMeshRenderer.isPressing(0L, t0));
        assertEquals(0f, PedalMeshRenderer.pressTravel(0L, t0));

        assertFalse(PedalMeshRenderer.isPressing(t0, t0));
        assertEquals(0f, PedalMeshRenderer.pressTravel(t0, t0));

        assertFalse(PedalMeshRenderer.isPressing(t0, t0 - 1_000_000L));
        assertEquals(0f, PedalMeshRenderer.pressTravel(t0, t0 - 1_000_000L));

        assertTrue(PedalMeshRenderer.isPressing(t0, t0 + 1_000_000L));
        assertTrue(PedalMeshRenderer.pressTravel(t0, t0 + 1_000_000L) > 0f);

        assertTrue(PedalMeshRenderer.isPressing(t0, t0 + 157_000_000L));
        assertTrue(PedalMeshRenderer.pressTravel(t0, t0 + 157_000_000L) > 0f);

        assertFalse(PedalMeshRenderer.isPressing(t0, t0 + 158_000_000L));
        assertEquals(0f, PedalMeshRenderer.pressTravel(t0, t0 + 158_000_000L));

        assertFalse(PedalMeshRenderer.isPressing(t0, t0 + 500_000_000L));
        assertEquals(0f, PedalMeshRenderer.pressTravel(t0, t0 + 500_000_000L));
    }

    @Test
    void floorPedalHashChangesOnEveryVisualProperty() {
        PedalSpec mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID);
        PedalSpec tu3 = PedalRegistry.get(PedalRegistry.TUNER_ID);
        assertNotNull(mt2);
        assertNotNull(tu3);
        PedalState state = mt2.defaultState();

        long base = PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state, Direction.NORTH, 0xF000F0, 0, false);
        assertEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state, Direction.NORTH, 0xF000F0, 0, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state, Direction.SOUTH, 0xF000F0, 0, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state, Direction.NORTH, 0x800080, 0, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state, Direction.NORTH, 0xF000F0, 1, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state.toggle(), Direction.NORTH, 0xF000F0, 0, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(mt2, state.withValue(0, (state.value(0) + 10) % 101),
                Direction.NORTH, 0xF000F0, 0, false));
        assertNotEquals(base, PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(tu3, tu3.defaultState(), Direction.NORTH, 0xF000F0, 0, false));
        assertNotEquals(
                PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(tu3, tu3.defaultState(), Direction.NORTH, 0xF000F0, 0, false),
                PedalboardRenderers.FloorPedalRenderer.hashFloorPedal(tu3, tu3.defaultState(), Direction.NORTH, 0xF000F0, 0, true));
    }

    @Test
    void tunerReadingReturnsNullWhenCleared() {
        PedalClientState.clear();
        assertNull(PedalClientState.tunerReading(12345L, 1));
    }
}
