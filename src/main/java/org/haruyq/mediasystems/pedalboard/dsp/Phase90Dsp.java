package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * MXR M101 Phase 90 iconic 4-stage analog JFET all-pass phaser with warm resonant feedback.
 * Controls: 0=SPEED (0..100 -> 0.12..7.50 Hz).
 */
public final class Phase90Dsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));
    private static final int STAGES = 4;

    private final double[] zL = new double[STAGES];
    private final double[] zR = new double[STAGES];
    private double fbL, fbR;
    private double speed = .38, speedTarget = .38;
    private double phase;

    public static double rateHz(int knob) {
        return 0.12 * Math.pow(62.5, knob / 100.0);
    }

    @Override
    public void configure(PedalState state) {
        speedTarget = rateHz(state.value(0));
    }

    @Override
    public void process(double[] stereo) {
        speed += (speedTarget - speed) * SMOOTH;
        phase += speed / Pcm.RATE;
        if (phase >= 1.0) phase -= 1.0;

        // Warm asymmetrical triangle-sine hybrid LFO with subtle stereo spread
        double lfoL = 0.5 + 0.5 * Math.sin(2.0 * Math.PI * phase);
        double lfoR = 0.5 + 0.5 * Math.sin(2.0 * Math.PI * (phase + 0.08));

        double coeffL = allPassCoeff(190.0 * Math.pow(14.5, lfoL));
        double coeffR = allPassCoeff(190.0 * Math.pow(14.5, lfoR));

        double yL = stereo[0] + 0.44 * fbL;
        double yR = stereo[1] + 0.44 * fbR;
        for (int i = 0; i < STAGES; i++) {
            double outL = -coeffL * yL + zL[i];
            zL[i] = yL + coeffL * outL;
            yL = outL;

            double outR = -coeffR * yR + zR[i];
            zR[i] = yR + coeffR * outR;
            yR = outR;
        }
        fbL = Math.tanh(yL);
        fbR = Math.tanh(yR);

        // Classic 50/50 dry+wet mix produces deep dual-notch Phase 90 sweep
        stereo[0] = 0.54 * stereo[0] + 0.52 * yL;
        stereo[1] = 0.54 * stereo[1] + 0.52 * yR;
    }

    private static double allPassCoeff(double freqHz) {
        double t = Math.tan(Math.PI * MsMath.clamp(freqHz, 60.0, 8_000.0) / Pcm.RATE);
        return (1.0 - t) / (1.0 + t);
    }

    public void reset() {
        for (int i = 0; i < STAGES; i++) {
            zL[i] = 0;
            zR[i] = 0;
        }
        fbL = 0;
        fbR = 0;
        phase = 0;
    }
}
