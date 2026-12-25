package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * Full 4-knob Compression Sustainer (BOSS CS-3 style).
 * Controls: 0=LEVEL (0..100), 1=TONE (0..100), 2=ATTACK (0..100), 3=SUSTAIN (0..100).
 */
public final class CompressorDsp implements PedalDsp {
    private static final double RELEASE = -Math.expm1(-1.0 / (.090 * Pcm.RATE));
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private double level = .55, tone = 50, attack = .45, sustain = .65;
    private double levelTarget = .55, toneTarget = 50, attackTarget = .45, sustainTarget = .65;
    private double envelope, gain = 1, targetGain = 1;
    private final BiquadFilter toneL = new BiquadFilter();
    private final BiquadFilter toneR = new BiquadFilter();
    private int update;

    public CompressorDsp() {
        toneL.setShelf(2_400, 0, true, Pcm.RATE);
        toneR.setShelf(2_400, 0, true, Pcm.RATE);
    }

    @Override
    public void configure(PedalState state) {
        levelTarget = state.value(0) / 100.0;
        toneTarget = state.value(1);
        attackTarget = state.value(2) / 100.0;
        sustainTarget = state.value(3) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        level += (levelTarget - level) * SMOOTH;
        tone += (toneTarget - tone) * SMOOTH;
        attack += (attackTarget - attack) * SMOOTH;
        sustain += (sustainTarget - sustain) * SMOOTH;

        double detector = Math.max(Math.abs(stereo[0]), Math.abs(stereo[1]));
        double attackSec = .002 + .022 * (1 - attack);
        double atkCoeff = -Math.expm1(-1.0 / (attackSec * Pcm.RATE));
        envelope += (detector - envelope) * (detector > envelope ? atkCoeff : RELEASE);

        if ((update++ & 15) == 0) {
            double excess = 20 * Math.log10(Math.max(1e-6, envelope)) + 16.5 + 11.5 * sustain;
            double knee = MsMath.clamp(excess + 3, 0, 6);
            double ratio = 1.8 + 6.4 * sustain;
            double reduction = (knee * knee / 12 + Math.max(0, excess - 3)) * (1 - 1 / ratio);
            double makeup = (2.2 + 6.8 * sustain) + (level - .5) * 12.0;
            targetGain = Math.pow(10, (makeup - reduction) / 20.0);

            double db = (tone - 50) * .18;
            toneL.setShelf(2_400, db, true, Pcm.RATE);
            toneR.setShelf(2_400, db, true, Pcm.RATE);
        }
        gain += (targetGain - gain) * (targetGain > gain ? RELEASE : atkCoeff);
        stereo[0] = toneL.next(stereo[0] * gain);
        stereo[1] = toneR.next(stereo[1] * gain);
    }
}
