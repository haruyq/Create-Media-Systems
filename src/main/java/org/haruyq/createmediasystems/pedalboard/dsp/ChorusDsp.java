package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Full 4-knob Stereo Chorus (BOSS CH-1 / CE-2W style).
 * Controls: 0=E.LEVEL (0..100), 1=EQ (0..100), 2=RATE (0..100), 3=DEPTH (0..100).
 */
public final class ChorusDsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));
    private final double[] bufferL = new double[Pcm.RATE * 45 / 1000];
    private final double[] bufferR = new double[Pcm.RATE * 45 / 1000];
    private final BiquadFilter eqL = new BiquadFilter();
    private final BiquadFilter eqR = new BiquadFilter();
    private double level = .60, eq = 50, rate = .95, depth = .65;
    private double levelTarget = .60, eqTarget = 50, rateTarget = .95, depthTarget = .65;
    private double phase;
    private int cursor, update;

    public static double rateHz(int knob) {
        return .15 * Math.pow(32.0, knob / 100.0);
    }

    public ChorusDsp() {
        eqL.setShelf(1_800, 0, true, Pcm.RATE);
        eqR.setShelf(1_800, 0, true, Pcm.RATE);
    }

    @Override
    public void configure(PedalState state) {
        levelTarget = state.value(0) / 100.0;
        eqTarget = state.value(1);
        rateTarget = rateHz(state.value(2));
        depthTarget = state.value(3) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        level += (levelTarget - level) * SMOOTH;
        eq += (eqTarget - eq) * SMOOTH;
        rate += (rateTarget - rate) * SMOOTH;
        depth += (depthTarget - depth) * SMOOTH;

        if ((update++ & 31) == 0) {
            double db = (eq - 50) * .20;
            eqL.setShelf(1_800, db, true, Pcm.RATE);
            eqR.setShelf(1_800, db, true, Pcm.RATE);
        }

        double dryL = stereo[0], dryR = stereo[1];
        bufferL[cursor] = dryL;
        bufferR[cursor] = dryR;

        double swing = .0014 + .0050 * depth;
        double tapL1 = tap(bufferL, .012 + swing * Math.sin(2 * Math.PI * phase));
        double tapL2 = tap(bufferL, .021 + .85 * swing * Math.sin(2 * Math.PI * (phase + .33)));
        double tapR1 = tap(bufferR, .015 + swing * Math.sin(2 * Math.PI * (phase + .18)));
        double tapR2 = tap(bufferR, .025 + .85 * swing * Math.sin(2 * Math.PI * (phase + .52)));

        if (++cursor == bufferL.length) cursor = 0;
        phase += rate / Pcm.RATE;
        if (phase >= 1) phase -= 1;

        double wetL = eqL.next(.61 * tapL1 + .39 * tapL2) * 1.15;
        double wetR = eqR.next(.61 * tapR1 + .39 * tapR2) * 1.15;
        double mix = .22 + .54 * level;
        stereo[0] = dryL + mix * (wetL - dryL);
        stereo[1] = dryR + mix * (wetR - dryR);
    }

    private double tap(double[] buffer, double seconds) {
        double index = cursor - seconds * Pcm.RATE;
        if (index < 0) index += buffer.length;
        int lower = (int) index;
        int upper = lower == buffer.length - 1 ? 0 : lower + 1;
        double frac = index - lower;
        return buffer[lower] + frac * (buffer[upper] - buffer[lower]);
    }
}
