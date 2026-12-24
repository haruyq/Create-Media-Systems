package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS AW-3 style 4-mode Dynamic Wah (UP / DOWN / SHARP / HUMANIZER dual-formant vowel filter).
 * Controls: 0=DECAY (0..100), 1=MANUAL (0..100), 2=SENS (0..100), 3=MODE (0..100 -> UP/DOWN/SHARP/HUMAN).
 */
public final class DynamicWahDsp implements PedalDsp {
    private static final double ATTACK = -Math.expm1(-1.0 / (.0035 * Pcm.RATE));
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private double decay = .50, manual = .45, sens = .65;
    private double decayTarget = .50, manualTarget = .45, sensTarget = .65;
    private int mode; // 0=UP, 1=DOWN, 2=SHARP, 3=HUMAN
    private double envelope;
    private final BiquadFilter f1L = new BiquadFilter(), f1R = new BiquadFilter();
    private final BiquadFilter f2L = new BiquadFilter(), f2R = new BiquadFilter();
    private int update;

    public static int modeIndex(int knob) {
        return knob < 25 ? 0 : knob < 50 ? 1 : knob < 75 ? 2 : 3;
    }

    public static String modeName(int knob) {
        return switch (modeIndex(knob)) {
            case 0 -> "UP";
            case 1 -> "DOWN";
            case 2 -> "SHARP";
            default -> "HUMAN";
        };
    }

    @Override
    public void configure(PedalState state) {
        decayTarget = state.value(0) / 100.0;
        manualTarget = state.value(1) / 100.0;
        sensTarget = state.value(2) / 100.0;
        mode = modeIndex(state.value(3));
    }

    @Override
    public void process(double[] stereo) {
        decay += (decayTarget - decay) * SMOOTH;
        manual += (manualTarget - manual) * SMOOTH;
        sens += (sensTarget - sens) * SMOOTH;

        double mono = Math.max(Math.abs(stereo[0]), Math.abs(stereo[1]));
        double releaseSec = .025 + .30 * decay;
        double release = -Math.expm1(-1.0 / (releaseSec * Pcm.RATE));
        envelope += (mono - envelope) * (mono > envelope ? ATTACK : release);

        double open = MsMath.clamp(envelope * (3.6 + 8.4 * sens), 0.0, 1.0);
        if ((update++ & 15) == 0) {
            if (mode == 3) {
                // Iconic BOSS AW-3 Humanizer: dual vocal formants morphing "oo" (u) -> "ah" (a) on pick attack!
                double shift = 0.78 + 0.44 * manual;
                double f1 = (310.0 + 440.0 * open) * shift;
                double f2 = (820.0 + 520.0 * open) * shift;
                f1L.setBandPassPeak(f1, 4.2, Pcm.RATE);
                f1R.setBandPassPeak(f1, 4.2, Pcm.RATE);
                f2L.setBandPassPeak(f2, 5.2, Pcm.RATE);
                f2R.setBandPassPeak(f2, 5.2, Pcm.RATE);
            } else {
                double baseHz = 220.0 * Math.pow(6.2, manual);
                double center;
                double q;
                if (mode == 1) {
                    // DOWN mode: starts bright on pick attack and sweeps downward as note decays, or inverse dip
                    double hi = Math.min(3_200.0, baseHz * 3.8);
                    double lo = Math.max(180.0, baseHz * 0.55);
                    center = hi * Math.pow(lo / hi, open);
                    q = 3.2;
                } else if (mode == 2) {
                    // SHARP mode: steep high-Q synth/acid dynamic peak
                    center = baseHz * Math.pow(6.8, open);
                    q = 6.2;
                } else {
                    // UP mode: punchy classic dynamic wah sweep
                    center = baseHz * Math.pow(5.5, open);
                    q = 3.0;
                }
                f1L.setBandPassPeak(center, q, Pcm.RATE);
                f1R.setBandPassPeak(center, q, Pcm.RATE);
            }
        }

        if (mode == 3) {
            double wetL = 2.6 * f1L.next(stereo[0]) + 2.1 * f2L.next(stereo[0]);
            double wetR = 2.6 * f1R.next(stereo[1]) + 2.1 * f2R.next(stereo[1]);
            stereo[0] = softLimit(0.24 * stereo[0] + 0.76 * wetL);
            stereo[1] = softLimit(0.24 * stereo[1] + 0.76 * wetR);
        } else {
            double gain = mode == 2 ? 2.85 : 2.35;
            double mix = mode == 2 ? 0.85 : 0.78;
            double wetL = gain * f1L.next(stereo[0]);
            double wetR = gain * f1R.next(stereo[1]);
            stereo[0] = softLimit(stereo[0] + mix * (wetL - stereo[0]));
            stereo[1] = softLimit(stereo[1] + mix * (wetR - stereo[1]));
        }
    }

    private static double softLimit(double x) {
        double ax = Math.abs(x);
        return ax <= 0.85 ? x : Math.copySign(0.85 + (ax - 0.85) / (1.0 + (ax - 0.85) / 0.14), x);
    }
}
