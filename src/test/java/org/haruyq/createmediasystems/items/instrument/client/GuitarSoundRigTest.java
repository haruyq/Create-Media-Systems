package org.haruyq.createmediasystems.items.instrument.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.synth.SoundFont;
import org.haruyq.createmediasystems.items.instrument.InstrumentState;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments.Kind;
import org.haruyq.createmediasystems.pedalboard.LiveOutputTracker;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.stream.Streams;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class GuitarSoundRigTest {
    private static SoundFont bank;

    @BeforeAll
    static void loadBank() throws Exception {
        try (var in = GuitarSoundRigTest.class.getResourceAsStream("/assets/create_media_systems/keyboard/a88mkii/generaluser_gs.sf3")) {
            assertNotNull(in, "Bundled generaluser_gs.sf3 missing");
            bank = SoundFont.read(ByteBuffer.wrap(in.readAllBytes()));
        }
    }

    @AfterAll
    static void releaseBank() {
        bank = null;
    }

    private static ResolvedRig rigWith(PedalChainDsp.Node... nodes) {
        var out = new LiveOutputTracker.Output(BlockPos.ZERO, Vec3.ZERO, Optional.empty(), Streams.Channel.MIX, 1f);
        return new ResolvedRig(true, List.of(nodes), List.of(out), false, List.of());
    }

    private record Stats(double rms, double peak, double diffRms) {}

    private static float[] renderChord(GuitarSound sound, boolean electric, long startNanos, long noteDelayNanos) {
        var state = new InstrumentState(Kind.STRATOCASTER);
        sound.update(state, 0, startNanos);
        int[] notes = {40, 47, 52}; // E2 power chord
        for (int n : notes) {
            int msg = InstrumentState.note(n, 96);
            state.apply(msg);
            sound.update(state, msg, startNanos + noteDelayNanos);
        }
        int totalFrames = 480 * 40; // 400 ms
        float[] out = new float[totalFrames];
        float[] l = new float[480];
        float[] r = new float[480];
        for (int blk = 0; blk < 40; blk++) {
            if (electric) {
                sound.renderElectric(l, r, 480);
                System.arraycopy(l, 0, out, blk * 480, 480);
            } else {
                sound.renderAcoustic(l, 480);
                System.arraycopy(l, 0, out, blk * 480, 480);
            }
        }
        return out;
    }

    private static Stats measure(float[] a, float[] ref) {
        double sumSq = 0, diffSq = 0, peak = 0;
        for (int i = 0; i < a.length; i++) {
            sumSq += a[i] * (double) a[i];
            peak = Math.max(peak, Math.abs(a[i]));
            if (ref != null) {
                double d = a[i] - ref[i];
                diffSq += d * d;
            }
        }
        return new Stats(Math.sqrt(sumSq / a.length), peak, ref == null ? 0 : Math.sqrt(diffSq / a.length));
    }

    @Test
    void allDefaultEffectorsAudiblyTransformCleanGuitarAndStallPreservesProgram() {
        var acUnplugged = new GuitarSound(() -> bank);
        float[] acousticDry = renderChord(acUnplugged, false, 1_000_000_000L, 0);
        Stats acDryStats = measure(acousticDry, null);

        var acPlugged = new GuitarSound(() -> bank);
        acPlugged.setRigForTest(rigWith());
        float[] acousticAmped = renderChord(acPlugged, false, 1_000_000_000L, 0);
        Stats acAmpedStats = measure(acousticAmped, null);
        assertTrue(acDryStats.rms > acAmpedStats.rms * 2.5,
                "Acoustic bleed should duck gently when electrically amplified");

        var cleanSound = new GuitarSound(() -> bank);
        cleanSound.setRigForTest(rigWith());
        float[] clean = renderChord(cleanSound, true, 1_000_000_000L, 0);
        Stats cleanStats = measure(clean, null);

        var mt2Sound = new GuitarSound(() -> bank);
        var mt2Def = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState();
        mt2Sound.setRigForTest(rigWith(new PedalChainDsp.Node("mt2", mt2Def, true)));
        Stats mt2Stats = measure(renderChord(mt2Sound, true, 1_000_000_000L, 0), clean);

        var wahSound = new GuitarSound(() -> bank);
        var wahDef = PedalRegistry.get(PedalRegistry.WAH_ID).defaultState();
        wahSound.setRigForTest(rigWith(new PedalChainDsp.Node("wah", wahDef, true)));
        Stats wahStats = measure(renderChord(wahSound, true, 1_000_000_000L, 0), clean);

        var tremSound = new GuitarSound(() -> bank);
        var tremDef = PedalRegistry.get(PedalRegistry.TREMOLO_ID).defaultState();
        tremSound.setRigForTest(rigWith(new PedalChainDsp.Node("trem", tremDef, true)));
        Stats tremStats = measure(renderChord(tremSound, true, 1_000_000_000L, 0), clean);

        var chorusSound = new GuitarSound(() -> bank);
        var chorusDef = PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState();
        chorusSound.setRigForTest(rigWith(new PedalChainDsp.Node("chorus", chorusDef, true)));
        Stats chorusStats = measure(renderChord(chorusSound, true, 1_000_000_000L, 0), clean);

        var compSound = new GuitarSound(() -> bank);
        var compDef = PedalRegistry.get(PedalRegistry.COMPRESSOR_ID).defaultState();
        compSound.setRigForTest(rigWith(new PedalChainDsp.Node("comp", compDef, true)));
        Stats compStats = measure(renderChord(compSound, true, 1_000_000_000L, 0), clean);

        // Regression test: waiting > 1s after opening screen must NOT drop Program 27 (Clean Guitar -> Piano)!
        var stalledSound = new GuitarSound(() -> bank);
        stalledSound.setRigForTest(rigWith());
        Stats stalledStats = measure(renderChord(stalledSound, true, 1_000_000_000L, 2_000_000_000L), clean);

        assertTrue(cleanStats.rms > 0.05, "Clean electric guitar too quiet: " + cleanStats.rms);
        assertTrue(mt2Stats.diffRms > cleanStats.rms * 1.5, "MT-2 must strongly distort clean guitar: " + mt2Stats.diffRms);
        assertTrue(wahStats.diffRms > cleanStats.rms * 0.65, "Auto Wah must strongly shape clean guitar: " + wahStats.diffRms);
        assertTrue(tremStats.diffRms > cleanStats.rms * 0.40, "Default Tremolo must strongly modulate clean guitar: " + tremStats.diffRms);
        assertTrue(chorusStats.diffRms > cleanStats.rms * 0.50, "Stereo Chorus must clearly modulate clean guitar: " + chorusStats.diffRms);
        assertTrue(compStats.rms > cleanStats.rms * 1.15, "Compressor must boost & sustain clean guitar: " + compStats.rms);
        assertTrue(stalledStats.diffRms < 0.005,
                "Program 27 was lost after >1s stall (diff=" + stalledStats.diffRms + ")");
    }

    @Test
    void disconnectedOrPowerBrokenRigProducesElectricSilence() {
        var disconnected = new GuitarSound(() -> bank);
        disconnected.setRigForTest(ResolvedRig.DISCONNECTED);
        Stats discStats = measure(renderChord(disconnected, true, 1_000_000_000L, 0), null);
        assertEquals(0.0, discStats.peak, 1e-6);

        var unpowered = new GuitarSound(() -> bank);
        var out = new LiveOutputTracker.Output(BlockPos.ZERO, Vec3.ZERO, Optional.empty(), Streams.Channel.MIX, 1f);
        unpowered.setRigForTest(new ResolvedRig(true, List.of(), List.of(out), true, List.of()));
        Stats unpowStats = measure(renderChord(unpowered, true, 1_000_000_000L, 0), null);
        assertEquals(0.0, unpowStats.peak, 1e-6);
    }
}
