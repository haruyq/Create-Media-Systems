package org.haruyq.mediasystems.amp.client;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.Direction;
import org.haruyq.mediasystems.amp.AmpRegistry;
import org.haruyq.mediasystems.amp.AmpSpec;
import org.haruyq.mediasystems.amp.AmpState;
import org.junit.jupiter.api.Test;

final class AmpMeshCacheTest {
    @Test
    void ampHashIsDeterministicAndSensitiveToEveryControl() {
        int testedControls = 0;
        for (AmpSpec spec : AmpRegistry.all()) {
            AmpState def = spec.defaultState();
            long base = AmpClient.hashAmp(spec, def, Direction.NORTH, 0xF000F0, 0);
            assertEquals(base, AmpClient.hashAmp(spec, def, Direction.NORTH, 0xF000F0, 0));
            assertNotEquals(base, AmpClient.hashAmp(spec, def, Direction.EAST, 0xF000F0, 0));
            assertNotEquals(base, AmpClient.hashAmp(spec, def, Direction.NORTH, 0x400040, 0));
            assertNotEquals(base, AmpClient.hashAmp(spec, def, Direction.NORTH, 0xF000F0, 1));

            for (var ctrl : spec.controls) {
                int cur = def.value(ctrl.index());
                int alt = cur == ctrl.min() ? ctrl.max() : ctrl.min();
                if (alt != cur) {
                    AmpState changed = def.withValue(ctrl.index(), alt);
                    assertNotEquals(base, AmpClient.hashAmp(spec, changed, Direction.NORTH, 0xF000F0, 0),
                            "Hash did not change for " + spec.id + " control " + ctrl.name());
                    testedControls++;
                }
            }
        }
        assertTrue(testedControls >= 30, "Expected to test controls across all built-in amps");
    }
}
