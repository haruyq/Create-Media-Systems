package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * BOSS NS-2 Noise Suppressor: fast-opening hysteresis noise gate with natural decay + clean MUTE mode.
 * Controls: 0=THRESHOLD (0..100), 1=DECAY (0..100), 2=MODE (0..59 = REDUCTION, 60..100 = MUTE).
 */
public final class NoiseSuppressorDsp implements PedalDsp {
    private static final double ENV_ATTACK = -Math.expm1(-1.0 / (.0012 * Pcm.RATE));
    private static final double ENV_RELEASE = -Math.expm1(-1.0 / (.028 * Pcm.RATE));
    private static final double GATE_OPEN = -Math.expm1(-1.0 / (.0008 * Pcm.RATE));
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private double threshold = .35, decay = .30;
    private double thresholdTarget = .35, decayTarget = .30;
    private boolean muteMode;
    private double envelope;
    private double gateGain = 1.0;
    private boolean gateOpen = true;
    private int holdSamples;

    public static String modeName(int knob) {
        return knob >= 60 ? "MUTE" : "REDUCTION";
    }

    @Override
    public void configure(PedalState state) {
        thresholdTarget = state.value(0) / 100.0;
        decayTarget = state.value(1) / 100.0;
        muteMode = state.value(2) >= 60;
    }

    @Override
    public void process(double[] stereo) {
        threshold += (thresholdTarget - threshold) * SMOOTH;
        decay += (decayTarget - decay) * SMOOTH;

        double level = Math.max(Math.abs(stereo[0]), Math.abs(stereo[1]));
        envelope += (level - envelope) * (level > envelope ? ENV_ATTACK : ENV_RELEASE);

        if (muteMode) {
            gateGain *= 0.992;
            stereo[0] *= gateGain;
            stereo[1] *= gateGain;
            return;
        }

        // Map threshold knob to -68 dB .. -18 dB linear amplitude with 4 dB hysteresis
        double openThresh = Math.pow(10.0, (-68.0 + 50.0 * threshold) / 20.0);
        double closeThresh = openThresh * 0.63;

        if (envelope >= openThresh) {
            gateOpen = true;
            holdSamples = (int) ((0.015 + 0.085 * decay) * Pcm.RATE);
        } else if (envelope < closeThresh) {
            if (holdSamples > 0) {
                holdSamples--;
            } else {
                gateOpen = false;
            }
        }

        double target = gateOpen ? 1.0 : 0.00025; // -72 dB quiet floor
        double decaySec = 0.014 + 0.38 * decay;
        double closeCoeff = -Math.expm1(-1.0 / (decaySec * Pcm.RATE));
        gateGain += (target - gateGain) * (target > gateGain ? GATE_OPEN : closeCoeff);

        stereo[0] *= gateGain;
        stereo[1] *= gateGain;
    }

    public void reset() {
        envelope = 0;
        gateGain = 1.0;
        gateOpen = true;
        holdSamples = 0;
    }
}
