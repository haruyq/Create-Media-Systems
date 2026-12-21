package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Full 3-knob Tremolo (BOSS TR-2 style): continuous triangle/sine to square chopper morphing.
 * Controls: 0=RATE (0..100 -> 0.8..13.5 Hz), 1=WAVE (0..100 -> smooth sine to hard square), 2=DEPTH (0..100).
 */
public final class TremoloDsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.012 * Pcm.RATE));

    private double rate = 4.4, depth = .70, wave = .25;
    private double rateTarget = 4.4, depthTarget = .70, waveTarget = .25;
    private double phase;

    public static double rateHz(int knob) {
        return .8 * Math.pow(17.0, knob / 100.0);
    }

    @Override
    public void configure(PedalState state) {
        rateTarget = rateHz(state.value(0));
        waveTarget = state.value(1) / 100.0;
        depthTarget = state.value(2) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        rate += (rateTarget - rate) * SMOOTH;
        depth += (depthTarget - depth) * SMOOTH;
        wave += (waveTarget - wave) * SMOOTH;

        // Smooth cosine trough (0 at phase=0, 1 at phase=0.5), shaped progressively toward square by WAVE.
        double cosine = Math.cos(2 * Math.PI * phase);
        double shaped = wave <= .01 ? cosine : Math.tanh(cosine * (1 + 10 * wave * wave)) / Math.tanh(1 + 10 * wave * wave);
        double lfo = .5 - .5 * shaped;
        phase += rate / Pcm.RATE;
        if (phase >= 1) phase -= 1;

        double gain = 1 - (.12 + .85 * depth) * lfo;
        stereo[0] *= gain;
        stereo[1] *= gain;
    }
}
