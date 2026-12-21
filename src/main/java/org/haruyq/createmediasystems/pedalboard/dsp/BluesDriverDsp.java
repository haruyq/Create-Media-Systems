package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * BOSS BD-2 Blues Driver style multi-stage JFET transparent overdrive (4x oversampled):
 * touch-sensitive amp-like breakup with full low-end, glassy presence bite, and crisp pick dynamics.
 * Controls: 0=LEVEL (0..100), 1=TONE (0..100), 2=GAIN (0..100).
 */
public final class BluesDriverDsp implements PedalDsp {
    private static final int OVER = 4;
    private static final int OVER_RATE = Pcm.RATE * OVER;
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private final BiquadFilter inHpL = BiquadFilter.highPass(65, OVER_RATE);
    private final BiquadFilter inHpR = BiquadFilter.highPass(65, OVER_RATE);
    private final BiquadFilter chimeL = new BiquadFilter();
    private final BiquadFilter chimeR = new BiquadFilter();
    private final BiquadFilter aaL = BiquadFilter.lowPass(17_500, OVER_RATE);
    private final BiquadFilter aaR = BiquadFilter.lowPass(17_500, OVER_RATE);
    private final BiquadFilter toneL = BiquadFilter.lowPass(4_200, Pcm.RATE);
    private final BiquadFilter toneR = BiquadFilter.lowPass(4_200, Pcm.RATE);
    private final BiquadFilter dcL = BiquadFilter.highPass(28, Pcm.RATE);
    private final BiquadFilter dcR = BiquadFilter.highPass(28, Pcm.RATE);

    private double level = .60, tone = .55, gain = .50;
    private double levelTarget = .60, toneTarget = .55, gainTarget = .50;
    private double prevL, prevR;
    private int toneUpdate;

    public BluesDriverDsp() {
        // Signature BD-2 glassy upper-mid presence sparkle (~2.2 kHz)
        chimeL.setPeak(2_200, 0.85, 4.2, OVER_RATE);
        chimeR.setPeak(2_200, 0.85, 4.2, OVER_RATE);
    }

    @Override
    public void configure(PedalState state) {
        levelTarget = state.value(0) / 100.0;
        toneTarget = state.value(1) / 100.0;
        gainTarget = state.value(2) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        level += (levelTarget - level) * SMOOTH;
        tone += (toneTarget - tone) * SMOOTH;
        gain += (gainTarget - gain) * SMOOTH;

        if ((toneUpdate++ & 15) == 0) {
            double cutoff = 1_100.0 * Math.pow(9.0, tone);
            toneL.setLowPass(cutoff, Pcm.RATE);
            toneR.setLowPass(cutoff, Pcm.RATE);
        }

        double preDrive = 1.6 + 15.0 * gain * gain;
        double stage2Drive = 1.4 + 4.8 * gain;
        double inL = stereo[0], inR = stereo[1];
        double outL = 0, outR = 0;

        for (int s = 1; s <= OVER; s++) {
            double t = s / (double) OVER;
            double xL = inHpL.next(prevL + (inL - prevL) * t);
            double xR = inHpR.next(prevR + (inR - prevR) * t);

            // Cascaded JFET stages with natural slight tube-like bias asymmetry
            double j1L = jfetStage(xL * preDrive);
            double j1R = jfetStage(xR * preDrive);
            double j2L = jfetStage(chimeL.next(j1L) * stage2Drive);
            double j2R = jfetStage(chimeR.next(j1R) * stage2Drive);

            outL = aaL.next(j2L);
            outR = aaR.next(j2R);
        }
        prevL = inL;
        prevR = inR;

        double makeup = (0.36 + 1.05 * level) / (0.88 + 0.25 * gain);
        stereo[0] = dcL.next(toneL.next(outL)) * makeup;
        stereo[1] = dcR.next(toneR.next(outR)) * makeup;
    }

    private static double jfetStage(double x) {
        double biased = x + 0.12;
        return (biased >= 0 ? Math.tanh(biased) : Math.tanh(biased * 1.18) / 1.12) - Math.tanh(0.12);
    }

    public void reset() {
        inHpL.reset();
        inHpR.reset();
        chimeL.reset();
        chimeR.reset();
        aaL.reset();
        aaR.reset();
        toneL.reset();
        toneR.reset();
        dcL.reset();
        dcR.reset();
        prevL = 0;
        prevR = 0;
    }
}
