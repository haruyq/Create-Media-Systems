package org.haruyq.createmediasystems.items.instrument.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.synth.SoundFont;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.synth.Synth;
import org.haruyq.createmediasystems.items.instrument.GuitarFrame;
import org.haruyq.createmediasystems.items.instrument.InstrumentState;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments.Kind;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuitarInputTest {
    private static SoundFont bank;

    @BeforeAll static void readTheBundledBank() throws IOException {
        try (var in = GuitarInputTest.class.getResourceAsStream("/assets/create_media_systems/keyboard/a88mkii/generaluser_gs.sf3")) {
            bank = SoundFont.read(ByteBuffer.wrap(in.readAllBytes()));
        }
    }

    private static short[] pluck(int block, double... notes) {
        short[] pcm = new short[GuitarFrame.SAMPLES];
        for (int i = 0; i < pcm.length; i++) {
            double t = (block * pcm.length + i) / 48000.0, sum = 0;
            for (double note : notes) {
                double phase = Math.TAU * 440 * Math.pow(2,(note-69)/12) * t;
                sum += Math.sin(phase) + .36*Math.sin(2*phase) + .19*Math.sin(3*phase) + .12*Math.sin(4*phase);
            }
            pcm[i] = (short)(sum * 24000 / (Math.max(1,notes.length)*1.7));
        }
        return pcm;
    }

    private static Set<Integer> notes(byte[] frame) {
        var found = new TreeSet<Integer>();
        for (int s = 0; s < 6; s++) if (frame[3*s+1] != 0)
            found.add((frame[3*s]&127) + InstrumentState.openString(s));
        return found;
    }

    @Test void transcribesTheFundamentalAcrossAllTwentyTwoFretsWithoutPlayingItsHarmonics() {
        for (int note = 40; note <= 86; note++) {
            var tracker = new GuitarTracker();
            byte[] result = null;
            for (int i = 0; i < 10; i++) result = tracker.analyze(pluck(i,note));
            assertEquals(Set.of(note), notes(result), "MIDI " + note);
        }
    }

    @Test void aChordUsesDistinctPlayableStringsAndReleasesOnSilence() {
        var tracker = new GuitarTracker();
        byte[] chord = null;
        for (int i = 0; i < 9; i++) chord = tracker.analyze(pluck(i,43,52,60));
        assertEquals(Set.of(43,52,60),notes(chord));
        assertEquals(3,chord[0]&127);
        assertEquals(2,chord[6]&127);
        assertEquals(1,chord[12]&127);
        for (int i = 0; i < 4; i++) chord = tracker.analyze(new short[GuitarFrame.SAMPLES]);
        assertTrue(notes(chord).isEmpty());
    }

    @Test void sixStringsInAnOpenEChordKeepTheirOwnOverlappingHarmonics() {
        var tracker = new GuitarTracker();
        byte[] chord = null;
        for (int i = 0; i < 12; i++) chord = tracker.analyze(pluck(i,40,47,52,56,59,64));
        assertEquals(Set.of(40,47,52,56,59,64), notes(chord));
        int[] expected = {0,2,2,1,0,0};
        for (int s = 0; s < expected.length; s++) assertEquals(expected[s], chord[3*s]&127);
    }

    @Test void aContinuousStringBendStaysOnTheOriginalFret() {
        var tracker = new GuitarTracker();
        double phase = 0;
        byte[] result = null;
        for (int block=0; block<21; block++) {
            var pcm = new short[GuitarFrame.SAMPLES];
            for (int i=0; i<pcm.length; i++) {
                double semitones = Math.clamp((block+i/(double)pcm.length-6)/7,0,1);
                phase += Math.TAU*440*Math.pow(2,(67+semitones-69)/12)/48000;
                pcm[i]=(short)(11000*(Math.sin(phase)+.19*Math.sin(phase*2)));
            }
            result=tracker.analyze(pcm);
        }
        assertEquals(Set.of(67),notes(result));
        assertTrue(result[17] >= 43, "bend on the high E string: "+Arrays.toString(result));
    }

    @Test void selectedInputAndIndependentNetworkBlocksKeepTheWaveform() {
        var input = new byte[GuitarFrame.SAMPLES*4];
        var expected = pluck(8,43,52,60);
        for (int i=0; i<expected.length; i++) {
            input[i*4+1]=80;
            input[i*4+2]=(byte)expected[i]; input[i*4+3]=(byte)(expected[i]>>8);
        }
        var mono=new short[expected.length];
        assertTrue(GuitarInput.channel(input,2,1,1,mono)>6000);
        assertArrayEquals(expected,mono);
        var enc=new GuitarPcm();
        enc.encode(pluck(1,40),new byte[18]);
        byte[] frame=enc.encode(mono,new byte[18]);
        assertTrue(GuitarFrame.valid(frame));
        var decoded=new GuitarPcm().decode(frame);
        double error=0, energy=0;
        for (int i=0;i<decoded.length;i++) {
            error+=Math.pow(mono[i]-decoded[i],2); energy+=(double)mono[i]*mono[i];
        }
        assertTrue(10*Math.log10(energy/error)>25);
        frame[0]=23; assertFalse(GuitarFrame.valid(frame));
        assertFalse(GuitarFrame.valid(new byte[GuitarFrame.BYTES-1]));
    }

    @Test void unpluggedGuitarPlaysOnlyQuietAcousticStringsAndNoElectricOutput() {
        var state = new InstrumentState(Kind.STRATOCASTER);
        int msg = InstrumentState.note(52, 108);
        state.apply(msg);
        var guitar = new GuitarSound(() -> bank);
        guitar.update(state, msg, 1_000_000);
        float[] ac = new float[2400], elL = new float[2400], elR = new float[2400];
        guitar.renderAcoustic(ac, ac.length);
        guitar.renderElectric(elL, elR, elL.length);
        double acEnergy = 0, elEnergy = 0;
        for (int i = 0; i < ac.length; i++) {
            acEnergy += ac[i] * ac[i];
            elEnergy += elL[i] * elL[i] + elR[i] * elR[i];
        }
        assertTrue(acEnergy > 1e-5, "Unplugged acoustic string tone should be softly audible");
        assertEquals(0.0, elEnergy, 1e-9, "Unplugged electric output must be silent");
    }

    @Test void connectedGuitarPlaysCleanElectricPickupAndPassesThroughPedals() {
        var output = new org.haruyq.createmediasystems.pedalboard.LiveOutputTracker.Output(
                net.minecraft.core.BlockPos.ZERO, net.minecraft.world.phys.Vec3.ZERO,
                java.util.Optional.empty(), org.haruyq.createmediasystems.stream.Streams.Channel.MIX, 1f);
        var cleanRig = new org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig(
                true, List.of(), List.of(output), false, List.of());

        var state = new InstrumentState(Kind.STRATOCASTER);
        var guitar = new GuitarSound(() -> bank);
        guitar.setRigForTest(cleanRig);
        var synth = new Synth(bank, 32, 16);
        synth.send(Synth.message(Synth.PROGRAM, 0, 27, 0));
        for (int[] note : new int[][]{{40, 78}, {47, 105}, {52, 98}}) {
            synth.send(Synth.message(Synth.NOTE_ON, 0, note[0], note[1]));
            int message = InstrumentState.note(note[0], note[1]);
            state.apply(message);
            guitar.update(state, message, 1_000_000);
        }
        float[] elL = new float[15 * Synth.BLOCK], elR = new float[elL.length];
        float[] left = new float[elL.length], right = new float[elL.length];
        double error = 0, energy = 0;
        for (int block = 0; block < 15; block++) {
            guitar.renderElectric(elL, elR, elL.length);
            synth.render(left, right, 0, elL.length / Synth.BLOCK);
            for (int i = 0; i < elL.length; i++) {
                double expected = (left[i] + right[i]) * GuitarSound.LEVEL;
                energy += expected * expected;
                error += (elL[i] - expected) * (elL[i] - expected);
            }
        }
        assertTrue(energy > .1);
        assertTrue(Math.sqrt(error / energy) < .02, "Clean pickup relative error " + Math.sqrt(error / energy));

        // Verify real line-in audio passes through a powered MT-2 pedal on the connected rig!
        var mt2State = org.haruyq.createmediasystems.pedalboard.PedalRegistry.get(
                org.haruyq.createmediasystems.pedalboard.PedalRegistry.METAL_ZONE_ID).defaultState().withValue(5, 100);
        var drivenRig = new org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig(
                true, List.of(new org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp.Node("mt2", mt2State, true)),
                List.of(output), false, List.of());
        var lineGuitar = new GuitarSound(() -> null);
        lineGuitar.setRigForTest(drivenRig);
        var input = new short[GuitarFrame.SAMPLES];
        for (int i = 0; i < input.length; i++) input[i] = (short) (11000 * Math.sin(5 * Math.TAU * i / input.length));
        float[] outL = new float[input.length], outR = new float[input.length];
        for (int i = 0; i < 8; i++) {
            lineGuitar.offer(input, true);
            lineGuitar.renderElectric(outL, outR, outL.length);
        }
        double fundamental = harmonic(outL, 1);
        assertTrue(fundamental > .05);
        assertTrue(harmonic(outL, 3) / fundamental > .15, "MT-2 in connected rig did not drive line input");
    }

    private static double harmonic(float[] signal, int multiple) {
        double real = 0, imaginary = 0;
        for (int i = 0; i < signal.length; i++) {
            double phase = 5 * multiple * Math.TAU * i / signal.length;
            real += signal[i] * Math.cos(phase);
            imaginary += signal[i] * Math.sin(phase);
        }
        return 2 * Math.hypot(real, imaginary) / signal.length;
    }

    @Test void everySampledGuitarPitchSurvivesASameTickReleaseEvenWhileTheBankIsLoading() {
        var output = new org.haruyq.createmediasystems.pedalboard.LiveOutputTracker.Output(
                net.minecraft.core.BlockPos.ZERO, net.minecraft.world.phys.Vec3.ZERO,
                java.util.Optional.empty(), org.haruyq.createmediasystems.stream.Streams.Channel.MIX, 1f);
        var cleanRig = new org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig(
                true, List.of(), List.of(output), false, List.of());
        for (int note = 40; note <= 86; note++) {
            var loaded = new SoundFont[1];
            var guitar = new GuitarSound(() -> loaded[0]);
            guitar.setRigForTest(cleanRig);
            var state = new InstrumentState(Kind.STRATOCASTER);
            for (int v : new int[]{96, 0}) {
                int message = InstrumentState.note(note, v);
                state.apply(message);
                guitar.update(state, message, 1_000_000);
            }
            float[] outL = new float[2400], outR = new float[2400];
            guitar.renderElectric(outL, outR, outL.length);
            for (float f : outL) assertEquals(0, f);
            loaded[0] = bank;
            guitar.renderElectric(outL, outR, outL.length);
            double energy = 0;
            for (float f : outL) energy += f * f;
            assertTrue(energy > .001, "Sampled guitar note " + note);
        }
    }
}
