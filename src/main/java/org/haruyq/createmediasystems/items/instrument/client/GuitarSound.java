package org.haruyq.createmediasystems.items.instrument.client;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.client.KeyboardAudio;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.synth.SoundFont;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.synth.Synth;
import org.haruyq.createmediasystems.items.instrument.GuitarFrame;
import org.haruyq.createmediasystems.items.instrument.InstrumentState;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig;
import org.haruyq.createmediasystems.pedalboard.client.PedalClientState;
import org.haruyq.createmediasystems.pedalboard.dsp.BiquadFilter;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Faithful Stratocaster sound model:
 * 1) Quiet unplugged acoustic string sound always heard softly right at the player's guitar.
 * 2) Clean pickup signal routed through the resolved physical pedalboard/floor-pedal graph
 *    ({@link PedalChainDsp}) and heard ONLY through connected speakers/mixers/amps.
 */
final class GuitarSound {
    /** Clean pickup level into the pedal chain (gives realistic single-coil headroom into stompboxes). */
    static final float LEVEL = .5f * .85f;
    private static final int CLEAN_GUITAR_PROGRAM = 27;

    private final Supplier<SoundFont> bank;

    // Independent acoustic voice (runs on the player's OpenAL emitter thread with zero drift/lock contention).
    private final InstrumentVoices acousticStrings = new InstrumentVoices();
    private Synth acousticSynth;
    private float[] acL = new float[0], acR = new float[0], acIn = new float[0];
    private final ArrayDeque<short[]> acousticLine = new ArrayDeque<>();
    private int acousticOffset;
    private boolean acousticPrimed;
    private final BiquadFilter acousticHp = BiquadFilter.highPass(420, Pcm.RATE);
    private final BiquadFilter acousticTwang = new BiquadFilter();

    // Independent electric pickup voice (runs on the speaker/SpatialAudio thread, through PedalChainDsp).
    private final InstrumentVoices electricStrings = new InstrumentVoices();
    private Synth electricSynth;
    private float[] elL = new float[0], elR = new float[0], elIn = new float[0];
    private final ArrayDeque<short[]> electricLine = new ArrayDeque<>();
    private int electricOffset;
    private boolean electricPrimed;
    private final PedalChainDsp pedalChain = new PedalChainDsp();
    private final double[] stereoWork = new double[2];
    private double electricShade, electricLow, electricVolume = 1, dc;

    private volatile ResolvedRig rig = ResolvedRig.DISCONNECTED;
    private volatile int lineVolume = 127, brightness = 78;

    GuitarSound() {
        this(() -> KeyboardAudio.bank(Minecraft.getInstance()));
    }

    GuitarSound(Supplier<SoundFont> bank) {
        this.bank = bank;
        acousticTwang.setPeak(2_650, 1.5, 5.5, Pcm.RATE);
    }

    void update(InstrumentState state, int message, long now) {
        lineVolume = state.volume();
        brightness = state.brightness();
        acousticStrings.update(state, message, now);
        electricStrings.update(state, message, now);
        // Feed live chromatic tuner pedals whenever a powered tuner is in the signal path.
        ResolvedRig current = rig;
        if (!current.activeTuners().isEmpty() && state.sounding()) {
            int note = state.lastNote();
            if (note >= state.kind.first && note <= state.kind.last()) {
                float bendCents = (state.bend() - InstrumentState.CENTER_BEND) * (200f / 8192f);
                int shifted = note + Math.round(bendCents / 100f);
                float remCents = bendCents - Math.round(bendCents / 100f) * 100f;
                PedalClientState.reportTunerPitch(current.activeTuners(), shifted, remCents);
            }
        }
    }

    void refreshRig(Player player) {
        rig = PedalClientState.resolveForPlayer(player.level(), player.getUUID());
    }

    void setRigForTest(ResolvedRig next) {
        rig = next;
    }

    ResolvedRig rig() {
        return rig;
    }

    void offer(short[] block, boolean local) {
        offerTo(acousticLine, block, local, true);
        offerTo(electricLine, block, local, false);
    }

    private synchronized void offerTo(ArrayDeque<short[]> queue, short[] block, boolean local, boolean acoustic) {
        if (block.length == 0) {
            queue.clear();
            if (acoustic) {
                acousticOffset = 0;
                acousticPrimed = false;
            } else {
                electricOffset = 0;
                electricPrimed = false;
            }
            return;
        }
        while (queue.size() >= (local ? 4 : 8)) {
            queue.removeFirst();
            if (acoustic) acousticOffset = 0;
            else electricOffset = 0;
        }
        queue.add(block);
        if (local || queue.size() >= 3) {
            if (acoustic) acousticPrimed = true;
            else electricPrimed = true;
        }
    }

    private synchronized void mixInputAcoustic(float[] signal, int frames) {
        if (!acousticPrimed) return;
        int at = 0;
        double gain = 1.0 / 32768.0;
        while (at < frames && !acousticLine.isEmpty()) {
            short[] block = acousticLine.getFirst();
            int take = Math.min(frames - at, GuitarFrame.SAMPLES - acousticOffset);
            for (int i = 0; i < take; i++) signal[at++] += (float) (block[acousticOffset++] * gain);
            if (acousticOffset == block.length) {
                acousticLine.removeFirst();
                acousticOffset = 0;
            }
        }
        if (at < frames) acousticPrimed = false;
    }

    private synchronized void mixInputElectric(float[] signal, int frames) {
        if (!electricPrimed) return;
        int at = 0;
        double gain = lineVolume / (127.0 * 32768.0);
        while (at < frames && !electricLine.isEmpty()) {
            short[] block = electricLine.getFirst();
            int take = Math.min(frames - at, GuitarFrame.SAMPLES - electricOffset);
            for (int i = 0; i < take; i++) signal[at++] += (float) (block[electricOffset++] * gain);
            if (electricOffset == block.length) {
                electricLine.removeFirst();
                electricOffset = 0;
            }
        }
        if (at < frames) electricPrimed = false;
    }

    /**
     * Renders the quiet, thin metallic unplugged acoustic string sound heard close to an electric guitar.
     */
    void renderAcoustic(float[] signal, int frames) {
        if (acL.length < frames) {
            acL = new float[frames];
            acR = new float[frames];
            acIn = new float[frames];
        } else {
            Arrays.fill(acIn, 0, frames, 0);
        }
        if (acousticSynth == null) {
            var font = bank.get();
            if (font != null) {
                acousticSynth = new Synth(font, 32, 16);
                acousticSynth.send(Synth.message(Synth.PROGRAM, 0, CLEAN_GUITAR_PROGRAM, 0));
            }
        }
        if (acousticSynth != null) {
            for (int start = 0; start < frames; start += Synth.BLOCK) {
                acousticStrings.nextBlock(acousticSynth);
                acousticSynth.render(acL, acR, start, 1);
            }
        } else {
            Arrays.fill(acL, 0, frames, 0);
            Arrays.fill(acR, 0, frames, 0);
        }
        mixInputAcoustic(acIn, frames);
        // When amplified electrically through speakers, keep unplugged string bleed subtle so effects dominate clearly!
        double acousticGain = rig.audibleElectrically() ? 0.04 : 0.13;
        for (int i = 0; i < frames; i++) {
            double raw = (acL[i] + acR[i]) * LEVEL + acIn[i];
            double plink = acousticTwang.next(acousticHp.next(raw));
            signal[i] = (float) (plink * acousticGain);
        }
    }

    /**
     * Renders stereo electric pickup audio processed through the resolved pedalboard/pedal signal chain.
     * Produces silence when disconnected, power-broken, or no output device is connected.
     */
    void renderElectric(float[] outLeft, float[] outRight, int frames) {
        ResolvedRig current = rig;
        if (!current.audibleElectrically()) {
            Arrays.fill(outLeft, 0, frames, 0);
            Arrays.fill(outRight, 0, frames, 0);
            return;
        }
        if (elL.length < frames) {
            elL = new float[frames];
            elR = new float[frames];
            elIn = new float[frames];
        } else {
            Arrays.fill(elIn, 0, frames, 0);
        }
        if (electricSynth == null) {
            var font = bank.get();
            if (font != null) {
                electricSynth = new Synth(font, 32, 16);
                electricSynth.send(Synth.message(Synth.PROGRAM, 0, CLEAN_GUITAR_PROGRAM, 0));
            }
        }
        if (electricSynth != null) {
            for (int start = 0; start < frames; start += Synth.BLOCK) {
                electricStrings.nextBlock(electricSynth);
                electricSynth.render(elL, elR, start, 1);
            }
        } else {
            Arrays.fill(elL, 0, frames, 0);
            Arrays.fill(elR, 0, frames, 0);
        }
        mixInputElectric(elIn, frames);
        pedalChain.configureRig(current.stages());

        double targetShade = (78 - brightness) / 53.0;
        double targetVolume = lineVolume / 127.0;
        for (int i = 0; i < frames; i++) {
            electricShade += .0025 * (targetShade - electricShade);
            electricVolume += .005 * (targetVolume - electricVolume);

            // Clean electric pickup signal (synth + direct line-in), shaped only by guitar tone/volume pots.
            double rawInput = elIn[i];
            dc += .008 * (rawInput - dc);
            double pickup = ((elL[i] + elR[i]) * LEVEL * electricVolume) + (rawInput - dc);
            electricLow += .16 * (pickup - electricLow);
            double toned = pickup + Math.clamp(electricShade, 0, 1) * (electricLow - pickup);

            outLeft[i] = (float) toned;
            outRight[i] = (float) toned;
        }
        pedalChain.processBlock(outLeft, outRight, frames);
        for (int i = 0; i < frames; i++) {
            outLeft[i] = Math.clamp(outLeft[i], -1f, 1f);
            outRight[i] = Math.clamp(outRight[i], -1f, 1f);
        }
    }
}
