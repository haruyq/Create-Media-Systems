package org.haruyq.createmediasystems.items.instrument.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.dsp.MetalZoneDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.playback.Pcm;
import org.junit.jupiter.api.Test;

final class MetalZoneDriveTest {
    private static final int RATE = Pcm.RATE;
    // Indices: 0=LEVEL, 1=LOW, 2=HIGH, 3=MID_FREQ, 4=MIDDLE, 5=DIST
    private static final PedalState FLAT = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState();

    @Test
    void distortionAddsHarmonicsAndLevelCanMuteTheEffect() {
        var mild = FLAT.withValue(5, 0);
        var hard = FLAT.withValue(5, 100);
        double mildThird = response(mild, 220, .035, 3) / response(mild, 220, .035, 1);
        double hardThird = response(hard, 220, .035, 3) / response(hard, 220, .035, 1);
        assertTrue(hardThird > .15 && hardThird > mildThird * 4, "DIST did not increase nonlinear harmonics");
        assertEquals(0, response(hard.withValue(0, 0), 220, .15, 1), 1e-6);
    }

    @Test
    void middleBoostAndCutTrackTheIndependentFrequencyControl() {
        assertEquals(200, MetalZoneDsp.midHertz(0));
        assertEquals(5_000, MetalZoneDsp.midHertz(100));
        var boost = FLAT.withValue(4, 100).withValue(3, 0);
        var cut = FLAT.withValue(4, 0).withValue(3, 0);
        assertEquals(15, dbChange(boost, 200), .25);
        assertEquals(-15, dbChange(cut, 200), .25);
        assertTrue(Math.abs(dbChange(boost, 5_000)) < .5);
        var upper = FLAT.withValue(4, 100).withValue(3, 100);
        assertEquals(15, dbChange(upper, 5_000), .25);
        assertTrue(Math.abs(dbChange(upper, 200)) < .5);
        assertEquals(0, dbChange(FLAT.withValue(3, 0), 200), 1e-4);
    }

    @Test
    void lowAndHighShelvesApplyIndependently() {
        var low = FLAT.withValue(1, 100);
        assertTrue(dbChange(low, 45) > 11 && Math.abs(dbChange(low, 6_000)) < .5);
        var high = FLAT.withValue(2, 0);
        assertTrue(dbChange(high, 9_000) < -11 && Math.abs(dbChange(high, 200)) < .5);
    }

    @Test
    void extremeSettingsRemainBoundedAndBypassIsDry() {
        var extreme = new PedalState(PedalRegistry.METAL_ZONE_ID, true, new int[]{100, 100, 100, 0, 100, 100});
        var rack = new PedalChainDsp(List.of(new PedalChainDsp.Node("mt2", extreme, true)));
        double peak = 0;
        for (int i = 0; i < RATE * 3; i++) {
            if (i % 8_000 == 0) {
                extreme = extreme.withValue(3, i % 16_000 == 0 ? 100 : 0);
                rack.configure(List.of(new PedalChainDsp.Node("mt2", extreme, true)));
            }
            double signal = rack.nextMono(.55 * Math.sin(i * .083) + .36 * Math.sin(i * .162));
            assertTrue(Double.isFinite(signal) && Math.abs(signal) < 1, "Non-finite or clipped output");
            peak = Math.max(peak, Math.abs(signal));
        }
        assertTrue(peak > .1);
        rack.configure(List.of(new PedalChainDsp.Node("mt2", extreme.withEnabled(false), true)));
        for (int i = 0; i < RATE / 5; i++) rack.nextMono(.21);
        assertEquals(.36, rack.nextMono(.36), 1e-4);
    }

    private static double dbChange(PedalState settings, int frequency) {
        return 20 * Math.log10(response(settings, frequency, .0008, 1) / response(FLAT, frequency, .0008, 1));
    }

    private static double response(PedalState settings, int frequency, double amplitude, int harmonic) {
        var drive = new MetalZoneDsp();
        drive.configure(settings);
        double[] frame = new double[2];
        // Settle control smoothing before measuring steady-state harmonic response.
        for (int i = 0; i < RATE / 4; i++) {
            frame[0] = 0;
            frame[1] = 0;
            drive.process(frame);
        }
        double real = 0, quadrature = 0;
        for (int i = 0; i < RATE; i++) {
            double phase = 2 * Math.PI * frequency * i / RATE;
            double s = amplitude * Math.sin(phase);
            frame[0] = s;
            frame[1] = s;
            drive.process(frame);
            if (i >= RATE / 2) {
                real += frame[0] * Math.cos(harmonic * phase);
                quadrature += frame[0] * Math.sin(harmonic * phase);
            }
        }
        return Math.hypot(real, quadrature) / (RATE / 4);
    }
}
