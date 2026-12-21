package org.haruyq.createmediasystems.amp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.haruyq.createmediasystems.amp.nam.NamAssetLibrary;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.JackKind;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp.AmpPowerSpec;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp.AmpPreampSpec;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp.CabinetIrSpec;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp.PedalStageSpec;
import org.junit.jupiter.api.Test;

/**
 * Verifies all 5 real-world guitar amplifiers (JC-120, '65 Twin Reverb, JCM800 2203, Dual Rectifier, EVH 5150III),
 * 3 4x12 cabinets, Speaker Cable jack compatibility, authentic real-world amp controls/effects, and full unified
 * PedalChainDsp rig processing with Serial FX Loop.
 */
final class AmpDspTest {
    @Test
    void allFiveAmpsAndThreeCabinetsRegisteredAndValid() {
        assertEquals(8, AmpRegistry.all().size());
        for (AmpSpec spec : AmpRegistry.all()) {
            AmpState def = spec.defaultState();
            CompoundTag nbt = def.save();
            AmpState reloaded = AmpState.load(nbt, spec.id);
            assertEquals(def, reloaded, "NBT round-trip mismatch for " + spec.id);

            if (spec.isAmplifier()) {
                assertFalse(spec.channels.isEmpty(), "Amplifier missing channels: " + spec.id);
                assertNotNull(spec.primaryInputJack(), "Amplifier missing primary input jack: " + spec.id);
                for (AmpSpec.ChannelSpec ch : spec.channels) {
                    assertNotNull(NamAssetLibrary.getNam(ch.defaultNamId()),
                            "Missing built-in NAM " + ch.defaultNamId() + " for " + spec.id);
                }
            }
            if (spec.hasBuiltInSpeaker()) {
                assertNotNull(spec.defaultIrId, "Combo/Cabinet missing default IR: " + spec.id);
                assertNotNull(NamAssetLibrary.getIr(spec.defaultIrId),
                        "Missing built-in IR " + spec.defaultIrId + " for " + spec.id);
            }
        }
    }

    @Test
    void speakerCableJackCompatibilityIsStrict() {
        assertTrue(JackKind.SPEAKER_OUT.compatibleWith(JackKind.SPEAKER_IN));
        assertTrue(JackKind.SPEAKER_IN.compatibleWith(JackKind.SPEAKER_OUT));
        assertFalse(JackKind.SPEAKER_OUT.compatibleWith(JackKind.SPEAKER_OUT));
        assertFalse(JackKind.SPEAKER_IN.compatibleWith(JackKind.SPEAKER_IN));
        assertFalse(JackKind.SPEAKER_OUT.compatibleWith(JackKind.AUDIO_IN));
        assertFalse(JackKind.SPEAKER_IN.compatibleWith(JackKind.AUDIO_OUT));
        assertFalse(JackKind.SPEAKER_OUT.compatibleWith(JackKind.DC_IN));
    }

    @Test
    void rolandJc120StereoChorusReverbAndPowerMute() {
        AmpSpec spec = AmpRegistry.get(AmpRegistry.ROLAND_JC_120_ID);
        assertNotNull(spec);
        AmpState chorusState = spec.defaultState()
                .withValue(spec.controlIndex("chorus_mode"), 2)
                .withValue(spec.controlIndex("depth"), 85)
                .withValue(spec.controlIndex("speed"), 55)
                .withValue(spec.controlIndex("reverb"), 75);

        AmpDsp.PreampStage pre = new AmpDsp.PreampStage(spec, "high", chorusState);
        AmpDsp.PowerAmpStage pwr = new AmpDsp.PowerAmpStage(spec, "high", chorusState);

        int frames = 4800;
        float[] l = sineBurst(frames, 220.0, 0.35f, frames);
        float[] r = l.clone();
        pre.processBlock(l, r, frames);
        pwr.processBlock(l, r, frames);

        double maxStereoDiff = 0.0;
        for (int i = 1000; i < frames; i++) {
            assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
            maxStereoDiff = Math.max(maxStereoDiff, Math.abs(l[i] - r[i]));
        }
        assertTrue(maxStereoDiff > 0.03,
                "JC-120 Dimensional Stereo Chorus should decorrelate L/R, got maxDiff=" + maxStereoDiff);

        // Feed silence -> built-in spring reverb tail should keep ringing!
        float[] tailL = new float[2400];
        float[] tailR = new float[2400];
        pwr.processBlock(tailL, tailR, tailL.length);
        assertTrue(rms(tailL, 0, 1200) > 0.005, "JC-120 spring reverb should produce audible tail");

        // Power OFF -> mutes smoothly to silence
        AmpState offState = chorusState.withValue(spec.controlIndex("power"), 0);
        pre.configure(offState);
        pwr.configure(offState);
        float[] offL = sineBurst(4800, 220.0, 0.4f, 4800);
        float[] offR = offL.clone();
        pre.processBlock(offL, offR, offL.length);
        pwr.processBlock(offL, offR, offL.length);
        assertTrue(rms(offL, 4000, 4800) < 0.002, "Power OFF should mute JC-120");
    }

    @Test
    void fenderTwinReverbOptoTremoloAndStandby() {
        AmpSpec spec = AmpRegistry.get(AmpRegistry.FENDER_TWIN_REVERB_ID);
        assertNotNull(spec);
        AmpState tremState = spec.defaultState()
                .withValue(spec.controlIndex("reverb"), 0)
                .withValue(spec.controlIndex("speed"), 65)
                .withValue(spec.controlIndex("intensity"), 95);

        // Vibrato channel engages opto-tremolo
        AmpDsp.PowerAmpStage vibPower = new AmpDsp.PowerAmpStage(spec, "vibrato", tremState);
        int frames = 16_000;
        float[] l = sineBurst(frames, 330.0, 0.35f, frames);
        float[] r = l.clone();
        vibPower.processBlock(l, r, frames);

        double minEnv = Double.POSITIVE_INFINITY;
        double maxEnv = 0.0;
        for (int start = 1000; start + 400 <= frames; start += 400) {
            double e = rms(l, start, start + 400);
            minEnv = Math.min(minEnv, e);
            maxEnv = Math.max(maxEnv, e);
        }
        assertTrue(maxEnv / Math.max(minEnv, 1e-6) > 1.8,
                "Twin Reverb Vibrato channel should modulate envelope strongly: max=" + maxEnv + " min=" + minEnv);

        // Standby = 0 mutes cleanly
        AmpState standbyOff = tremState.withValue(spec.controlIndex("standby"), 0);
        vibPower.configure(standbyOff);
        float[] sbL = sineBurst(4800, 330.0, 0.35f, 4800);
        float[] sbR = sbL.clone();
        vibPower.processBlock(sbL, sbR, sbL.length);
        assertTrue(rms(sbL, 4000, 4800) < 0.002, "Standby OFF should mute Twin Reverb");
    }

    @Test
    void marshallJcm800HighInputDrivesHarderThanLowInput() {
        AmpSpec spec = AmpRegistry.get(AmpRegistry.MARSHALL_JCM800_ID);
        assertNotNull(spec);
        AmpState state = spec.defaultState().withValue(spec.controlIndex("preamp"), 40);

        AmpDsp.PreampStage highPre = new AmpDsp.PreampStage(spec, "high", state);
        AmpDsp.PreampStage lowPre = new AmpDsp.PreampStage(spec, "low", state);

        float[] hL = sineBurst(2048, 196.0, 0.20f, 2048);
        float[] hR = hL.clone();
        float[] lL = hL.clone();
        float[] lR = hL.clone();
        highPre.processBlock(hL, hR, hL.length);
        lowPre.processBlock(lL, lR, lL.length);

        double highRms = rms(hL, 512, 2048);
        double lowRms = rms(lL, 512, 2048);
        assertTrue(highRms > lowRms * 1.25,
                "JCM800 HIGH jack (" + highRms + ") should drive harder than LOW jack (" + lowRms + ")");
    }

    @Test
    void mesaDualRectifierSwitchesThreeChannelsSoloBoostAndTubeSag() {
        AmpSpec spec = AmpRegistry.get(AmpRegistry.MESA_DUAL_RECTIFIER_ID);
        assertNotNull(spec);
        AmpState ch0 = spec.defaultState().withValue(spec.controlIndex("channel"), 0);
        AmpState ch1 = ch0.withValue(spec.controlIndex("channel"), 1);
        AmpState ch2 = ch0.withValue(spec.controlIndex("channel"), 2);
        assertNotEquals(spec.resolvedNamId(ch0), spec.resolvedNamId(ch1));
        assertNotEquals(spec.resolvedNamId(ch1), spec.resolvedNamId(ch2));

        // Crossfade smoothly across channels with zero NaNs
        AmpDsp.PreampStage pre = new AmpDsp.PreampStage(spec, "in", ch0);
        for (AmpState s : List.of(ch0, ch1, ch2)) {
            pre.configure(s);
            float[] l = sineBurst(1500, 146.8, 0.25f, 1500);
            float[] r = l.clone();
            pre.processBlock(l, r, l.length);
            for (float v : l) assertTrue(Float.isFinite(v));
            assertTrue(rms(l, 500, 1500) > 0.02);
        }

        // Solo boost raises output RMS over Solo=0
        AmpState basePwr = ch2.withValue(spec.controlIndex("master"), 35)
                .withValue(spec.controlIndex("output"), 35)
                .withValue(spec.controlIndex("solo"), 0);
        AmpState soloPwr = basePwr.withValue(spec.controlIndex("solo"), 100);
        AmpDsp.PowerAmpStage pBase = new AmpDsp.PowerAmpStage(spec, "in", basePwr);
        AmpDsp.PowerAmpStage pSolo = new AmpDsp.PowerAmpStage(spec, "in", soloPwr);
        float[] aL = sineBurst(2048, 220.0, 0.30f, 2048);
        float[] bL = aL.clone();
        pBase.processBlock(aL, aL.clone(), aL.length);
        pSolo.processBlock(bL, bL.clone(), bL.length);
        assertTrue(rms(bL, 512, 2048) > rms(aL, 512, 2048) * 1.25, "Solo knob should boost output level");

        // Vacuum Tube Rectifier + Spongy engages sag compression cleanly
        AmpState sagState = ch2.withValue(spec.controlIndex("rectifier"), 1)
                .withValue(spec.controlIndex("bold_spongy"), 0);
        AmpDsp.PowerAmpStage pSag = new AmpDsp.PowerAmpStage(spec, "in", sagState);
        float[] sL = sineBurst(2400, 110.0, 0.70f, 2400);
        pSag.processBlock(sL, sL.clone(), sL.length);
        for (float v : sL) assertTrue(Float.isFinite(v));
    }

    @Test
    void evh5150iiiChannelsAndResonanceLowEnd() {
        AmpSpec spec = AmpRegistry.get(AmpRegistry.EVH_5150III_ID);
        assertNotNull(spec);
        AmpState green = spec.defaultState().withValue(spec.controlIndex("channel"), 0);
        AmpState blue = green.withValue(spec.controlIndex("channel"), 1);
        AmpState red = green.withValue(spec.controlIndex("channel"), 2);
        assertEquals("builtin:evh_5150_green", spec.resolvedNamId(green));
        assertEquals("builtin:evh_5150_blue", spec.resolvedNamId(blue));
        assertEquals("builtin:evh_5150_red", spec.resolvedNamId(red));

        // Resonance boosts 80 Hz sub-low power amp response
        AmpState resLow = blue.withValue(spec.controlIndex("resonance"), 0).withValue(spec.controlIndex("volume"), 40);
        AmpState resHigh = blue.withValue(spec.controlIndex("resonance"), 100).withValue(spec.controlIndex("volume"), 40);
        AmpDsp.PowerAmpStage pLow = new AmpDsp.PowerAmpStage(spec, "in", resLow);
        AmpDsp.PowerAmpStage pHigh = new AmpDsp.PowerAmpStage(spec, "in", resHigh);
        float[] lo = sineBurst(3000, 80.0, 0.25f, 3000);
        float[] hi = lo.clone();
        pLow.processBlock(lo, lo.clone(), lo.length);
        pHigh.processBlock(hi, hi.clone(), hi.length);
        assertTrue(rms(hi, 1000, 3000) > rms(lo, 1000, 3000) * 1.4,
                "EVH 5150III Resonance=10 should boost 80 Hz lows vs Resonance=0");
    }

    @Test
    void unifiedPedalChainWithFxLoopAndCabinetIr() {
        AmpSpec jcm = AmpRegistry.get(AmpRegistry.MARSHALL_JCM800_ID);
        AmpSpec cab = AmpRegistry.get(AmpRegistry.MARSHALL_1960A_ID);
        assertNotNull(jcm);
        assertNotNull(cab);

        PedalState ts9 = PedalRegistry.get(PedalRegistry.TUBE_SCREAMER_ID).defaultState().withEnabled(true);
        PedalState delay = PedalRegistry.get(PedalRegistry.DIGITAL_DELAY_ID).defaultState().withEnabled(true);
        AmpState jcmState = jcm.defaultState();
        AmpState cabState = cab.defaultState();

        PedalChainDsp chain = new PedalChainDsp();
        chain.configureRig(List.of(
                new PedalStageSpec("front_ts9", ts9, true),
                new AmpPreampSpec("jcm_pre", jcmState, "high"),
                new PedalStageSpec("fx_delay", delay, true),
                new AmpPowerSpec("jcm_pwr", jcmState, "high"),
                new CabinetIrSpec("cab_1960a", cabState)
        ));

        // Process 4 blocks of 960 frames (exact CMS OpenAL 20 ms block size)
        double totalEnergy = 0.0;
        for (int blk = 0; blk < 4; blk++) {
            float[] l = sineBurst(960, 110.0, 0.25f, 960);
            float[] r = l.clone();
            chain.processBlock(l, r, 960);
            for (int i = 0; i < 960; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
                totalEnergy += (double) l[i] * l[i];
            }
            // Mid-stream switch JCM800 -> Dual Rectifier & verify click-free finite crossfade
            if (blk == 1) {
                AmpSpec recto = AmpRegistry.get(AmpRegistry.MESA_DUAL_RECTIFIER_ID);
                AmpState rectoState = recto.defaultState();
                chain.configureRig(List.of(
                        new PedalStageSpec("front_ts9", ts9, true),
                        new AmpPreampSpec("recto_pre", rectoState, "in"),
                        new PedalStageSpec("fx_delay", delay, true),
                        new AmpPowerSpec("recto_pwr", rectoState, "in"),
                        new CabinetIrSpec("cab_1960a", cabState)
                ));
            }
        }
        assertTrue(Math.sqrt(totalEnergy / (4 * 960)) > 0.05, "Full rig output should be audible");
    }

    private static float[] sineBurst(int total, double freqHz, float amp, int burstFrames) {
        float[] out = new float[total];
        for (int i = 0; i < Math.min(total, burstFrames); i++) {
            out[i] = (float) (amp * Math.sin(2.0 * Math.PI * freqHz * i / 48_000.0));
        }
        return out;
    }

    private static double rms(float[] arr, int from, int to) {
        double sum = 0.0;
        for (int i = from; i < to; i++) sum += (double) arr[i] * arr[i];
        return Math.sqrt(sum / Math.max(1, to - from));
    }
}
