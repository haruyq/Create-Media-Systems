package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS BF-2 / BF-3 style Analog BBD Stereo Flanger: ultra-short modulated comb delay line
 * with exponential LFO sweep and soft-limited resonant feedback for jet-plane metallic sweeps.
 * Controls: 0=MANUAL (0..100), 1=DEPTH (0..100), 2=RATE (0..100), 3=RES (0..100).
 */
public final class FlangerDsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));
    private static final int BUF_LEN = Pcm.RATE * 25 / 1000; // 25 ms max buffer

    private final double[] bufL = new double[BUF_LEN];
    private final double[] bufR = new double[BUF_LEN];
    private final BiquadFilter fbDampL = BiquadFilter.lowPass(7_200, Pcm.RATE);
    private final BiquadFilter fbDampR = BiquadFilter.lowPass(7_200, Pcm.RATE);

    private double manual = .45, depth = .65, rate = .50, res = .65;
    private double manualTarget = .45, depthTarget = .65, rateTarget = .50, resTarget = .65;
    private double phase;
    private int cursor;

    public static double rateHz(int knob) {
        return 0.08 * Math.pow(75.0, knob / 100.0);
    }

    @Override
    public void configure(PedalState state) {
        manualTarget = state.value(0) / 100.0;
        depthTarget = state.value(1) / 100.0;
        rateTarget = rateHz(state.value(2));
        resTarget = state.value(3) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        manual += (manualTarget - manual) * SMOOTH;
        depth += (depthTarget - depth) * SMOOTH;
        rate += (rateTarget - rate) * SMOOTH;
        res += (resTarget - res) * SMOOTH;

        // Smooth triangle-sine hybrid LFO with stereo offset for lush analog jet sweep
        double lfoL = 0.5 + 0.5 * Math.sin(2.0 * Math.PI * phase);
        double lfoR = 0.5 + 0.5 * Math.sin(2.0 * Math.PI * (phase + 0.14));

        // Exponential delay sweep (0.45 ms .. 11.5 ms) so comb pitch glides evenly across octaves
        double minMs = 0.45 + 4.8 * manual;
        double maxMs = minMs + 0.35 + 6.2 * depth;
        double delayL = (minMs * Math.pow(maxMs / minMs, lfoL)) * 0.001;
        double delayR = (minMs * Math.pow(maxMs / minMs, lfoR)) * 0.001;

        double wetL = tap(bufL, delayL);
        double wetR = tap(bufR, delayR);

        double fb = 0.86 * res;
        bufL[cursor] = Math.tanh(stereo[0] + fb * fbDampL.next(wetL));
        bufR[cursor] = Math.tanh(stereo[1] + fb * fbDampR.next(wetR));
        if (++cursor == BUF_LEN) cursor = 0;

        phase += rate / Pcm.RATE;
        if (phase >= 1.0) phase -= 1.0;

        // Classic 50/50 dry+wet flanger comb cancellation with gentle headroom limiter
        double outL = 0.58 * stereo[0] + 0.58 * wetL;
        double outR = 0.58 * stereo[1] + 0.58 * wetR;
        stereo[0] = MsMath.clamp(outL, -0.96, 0.96);
        stereo[1] = MsMath.clamp(outR, -0.96, 0.96);
    }

    private double tap(double[] buf, double seconds) {
        double idx = cursor - seconds * Pcm.RATE;
        while (idx < 0) idx += BUF_LEN;
        int i0 = (int) idx % BUF_LEN;
        int i1 = (i0 + 1) % BUF_LEN;
        double frac = idx - Math.floor(idx);
        return buf[i0] + frac * (buf[i1] - buf[i0]);
    }
}
