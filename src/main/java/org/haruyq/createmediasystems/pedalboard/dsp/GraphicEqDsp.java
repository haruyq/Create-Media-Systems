package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * BOSS GE-7 7-Band Graphic Equalizer (+ master LEVEL fader).
 * Controls: 0..6 = 100 / 200 / 400 / 800 / 1.6k / 3.2k / 6.4k Hz (-15..+15 dB),
 * 7 = LEVEL (-15..+15 dB clean boost/cut).
 */
public final class GraphicEqDsp implements PedalDsp {
    public static final double[] BANDS_HZ = {100, 200, 400, 800, 1_600, 3_200, 6_400};
    private static final double SMOOTH = -Math.expm1(-1.0 / (.012 * Pcm.RATE));

    private final BiquadFilter[] bandsL = new BiquadFilter[BANDS_HZ.length];
    private final BiquadFilter[] bandsR = new BiquadFilter[BANDS_HZ.length];
    private final int[] lastBands = new int[BANDS_HZ.length];
    private double levelGain = 1.0, levelTarget = 1.0;

    public GraphicEqDsp() {
        for (int i = 0; i < BANDS_HZ.length; i++) {
            bandsL[i] = new BiquadFilter();
            bandsR[i] = new BiquadFilter();
            lastBands[i] = -1;
        }
    }

    public static double sliderDb(int value) {
        return (value - 50) * 0.30; // -15.0 dB .. +15.0 dB
    }

    @Override
    public void configure(PedalState state) {
        for (int i = 0; i < BANDS_HZ.length; i++) {
            int v = state.value(i);
            if (v != lastBands[i]) {
                lastBands[i] = v;
                double db = sliderDb(v);
                bandsL[i].setPeak(BANDS_HZ[i], 1.41, db, Pcm.RATE);
                bandsR[i].setPeak(BANDS_HZ[i], 1.41, db, Pcm.RATE);
            }
        }
        levelTarget = Math.pow(10.0, sliderDb(state.value(7)) / 20.0);
    }

    @Override
    public void process(double[] stereo) {
        levelGain += (levelTarget - levelGain) * SMOOTH;
        double l = stereo[0];
        double r = stereo[1];
        for (int i = 0; i < BANDS_HZ.length; i++) {
            l = bandsL[i].next(l);
            r = bandsR[i].next(r);
        }
        stereo[0] = Math.tanh(l * levelGain * 0.62) / 0.62;
        stereo[1] = Math.tanh(r * levelGain * 0.62) / 0.62;
    }

    public void reset() {
        for (int i = 0; i < BANDS_HZ.length; i++) {
            bandsL[i].reset();
            bandsR[i].reset();
        }
    }
}
