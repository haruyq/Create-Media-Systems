package org.haruyq.createmediasystems.items.instrument.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.playback.Pcm;
import org.junit.jupiter.api.Test;

final class PedalRackTest {
    private static final int RATE = Pcm.RATE;

    @Test
    void wahTracksPickStrengthAndCompressorReducesDynamicRange() {
        double soft = wahBandRatio(.009);
        double hard = wahBandRatio(.23);
        assertTrue(hard > soft * 1.40, "The wah didn't open for the louder input: " + soft + " to " + hard);
        assertTrue(compressorGain(.015) > 1.08, "Quiet notes didn't receive make-up gain");
        assertTrue(compressorGain(.48) < .78, "Loud notes weren't compressed");
    }

    @Test
    void tremoloCyclesChorusDelaysAndTunerMutesWhenEngaged() {
        var tremState = PedalRegistry.get(PedalRegistry.TREMOLO_ID).defaultState()
                .withValue(0, 60) // ~4.4 Hz rate
                .withValue(1, 0) // smooth sine wave
                .withValue(2, 100); // full depth
        var tremolo = new PedalChainDsp(List.of(new PedalChainDsp.Node("trem", tremState, true)));
        assertEquals(.1, tremolo.nextMono(.1), .002);
        double minVal = 1.0;
        for (int i = 1; i < RATE / 2; i++) minVal = Math.min(minVal, tremolo.nextMono(.1));
        assertTrue(minVal < .015, "The tremolo amplitude didn't dip deeply: " + minVal);

        var chorusState = PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState()
                .withValue(0, 100).withValue(3, 100);
        var chorus = new PedalChainDsp(List.of(new PedalChainDsp.Node("chorus", chorusState, true)));
        chorus.nextMono(.5);
        double firstTap = 0, secondTap = 0;
        for (int i = 1; i < (int) (RATE * .036); i++) {
            double sample = Math.abs(chorus.nextMono(0));
            if (i < (int) (RATE * .019)) firstTap += sample;
            else secondTap += sample;
        }
        assertTrue(firstTap > .08 && secondTap > .05, "Chorus delayed copies were lost");

        // Tuner mutes audio when engaged and passes dry audio when bypassed.
        var tunerOn = PedalRegistry.get(PedalRegistry.TUNER_ID).defaultState().withEnabled(true);
        var tuner = new PedalChainDsp(List.of(new PedalChainDsp.Node("tuner", tunerOn, true)));
        assertEquals(0.0, tuner.nextMono(.42), 1e-6);
        tuner.configure(List.of(new PedalChainDsp.Node("tuner", tunerOn.withEnabled(false), true)));
        for (int i = 0; i < RATE / 4; i++) tuner.nextMono(.42);
        assertEquals(.42, tuner.nextMono(.42), 1e-4);
    }

    @Test
    void bypassAndUnpoweredBoardPedalBehaveCleanly() {
        var comp = PedalRegistry.get(PedalRegistry.COMPRESSOR_ID).defaultState().withValue(3, 100);
        var rack = new PedalChainDsp(List.of(new PedalChainDsp.Node("c", comp, true)));
        double previous = 0;
        for (int i = 0; i < RATE / 2; i++) previous = rack.nextMono(.48);
        rack.configure(List.of(new PedalChainDsp.Node("c", comp.withEnabled(false), true)));
        assertEquals(previous, rack.nextMono(.48), .002);
        for (int i = 0; i < RATE / 5; i++) rack.nextMono(.48);
        assertEquals(.48, rack.nextMono(.48), 1e-4);

        // Unpowered active pedal stops signal completely!
        rack.configure(List.of(new PedalChainDsp.Node("c", comp.withEnabled(true), false)));
        for (int i = 0; i < RATE / 5; i++) rack.nextMono(.48);
        assertEquals(0.0, rack.nextMono(.48), 1e-4);
    }

    private static double wahBandRatio(double amplitude) {
        var wah = PedalRegistry.get(PedalRegistry.WAH_ID).defaultState()
                .withValue(0, 100).withValue(1, 80).withValue(3, 85);
        var rack = new PedalChainDsp(List.of(new PedalChainDsp.Node("wah", wah, true)));
        double upper = 0, lower = 0;
        for (int i = 0; i < RATE; i++) {
            double low = Math.sin(2 * Math.PI * 260 * i / RATE);
            double high = Math.sin(2 * Math.PI * 1950 * i / RATE);
            double output = rack.nextMono(amplitude * (low + high));
            if (i >= RATE / 2) {
                upper += output * high;
                lower += output * low;
            }
        }
        return Math.abs(upper / lower);
    }

    private static double compressorGain(double amplitude) {
        var comp = PedalRegistry.get(PedalRegistry.COMPRESSOR_ID).defaultState()
                .withValue(0, 60).withValue(3, 95);
        var rack = new PedalChainDsp(List.of(new PedalChainDsp.Node("comp", comp, true)));
        double inputEnergy = 0, outputEnergy = 0;
        for (int i = 0; i < RATE / 2; i++) {
            double sample = amplitude * Math.sin(2 * Math.PI * 380 * i / RATE);
            double output = rack.nextMono(sample);
            if (i >= RATE / 4) {
                inputEnergy += sample * sample;
                outputEnergy += output * output;
            }
        }
        return Math.sqrt(outputEnergy / inputEnergy);
    }
}
