package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * Full 4-knob Auto Wah / Envelope Filter (BOSS AW-3 / Q-Tron style).
 * Controls: 0=SENS (0..100), 1=RES (0..100), 2=DECAY (0..100), 3=RANGE (0..100).
 */
public final class AutoWahDsp implements PedalDsp {
    private static final double ATTACK = -Math.expm1(-1.0 / (.005 * Pcm.RATE));
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private double sens = .65, res = .55, decay = .50, range = .60;
    private double sensTarget = .65, resTarget = .55, decayTarget = .50, rangeTarget = .60;
    private double envelope;
    private final BiquadFilter filterL = new BiquadFilter();
    private final BiquadFilter filterR = new BiquadFilter();
    private int update;

    @Override
    public void configure(PedalState state) {
        sensTarget = state.value(0) / 100.0;
        resTarget = state.value(1) / 100.0;
        decayTarget = state.value(2) / 100.0;
        rangeTarget = state.value(3) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        sens += (sensTarget - sens) * SMOOTH;
        res += (resTarget - res) * SMOOTH;
        decay += (decayTarget - decay) * SMOOTH;
        range += (rangeTarget - range) * SMOOTH;

        double mono = Math.max(Math.abs(stereo[0]), Math.abs(stereo[1]));
        double releaseSeconds = .035 + .22 * decay;
        double release = -Math.expm1(-1.0 / (releaseSeconds * Pcm.RATE));
        envelope += (mono - envelope) * (mono > envelope ? ATTACK : release);

        if ((update++ & 15) == 0) {
            double open = MsMath.clamp(envelope * (3.2 + 7.5 * sens), 0, 1);
            double baseHz = 210 + 110 * range;
            double center = baseHz * Math.pow(5.4 + 2.6 * range, open);
            double q = 1.35 + 3.0 * res;
            filterL.setBandPassPeak(center, q, Pcm.RATE);
            filterR.setBandPassPeak(center, q, Pcm.RATE);
        }
        double wetMix = .52 + .38 * res;
        double wetGain = 2.0 + .85 * res;
        stereo[0] = stereo[0] + wetMix * (wetGain * filterL.next(stereo[0]) - stereo[0]);
        stereo[1] = stereo[1] + wetMix * (wetGain * filterR.next(stereo[1]) - stereo[1]);
    }
}
