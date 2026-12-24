package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS DS-1 Distortion: 4x oversampled transistor boost + hard symmetrical silicon diode clipping
 * followed by the iconic passive seesaw tilt TONE filter (mid-scooped rock crunch & searing bite).
 * Controls: 0=TONE (0..100), 1=LEVEL (0..100), 2=DIST (0..100).
 */
public final class DistortionDsp implements PedalDsp {
    private static final int OVERSAMPLE = 4;
    private static final int DRIVE_RATE = Pcm.RATE * OVERSAMPLE;
    private static final int CONTROL_INTERVAL = 32;
    private static final double CONTROL_SLEW = -Math.expm1(-CONTROL_INTERVAL / (.018 * Pcm.RATE));

    private final double[] pos = {45, 65, 70};
    private final int[] target = {45, 65, 70};
    private final BiquadFilter preHp = BiquadFilter.highPass(110, DRIVE_RATE);
    private final BiquadFilter preBite = new BiquadFilter();
    private final BiquadFilter aa1 = BiquadFilter.lowPass(9_200, DRIVE_RATE);
    private final BiquadFilter aa2 = BiquadFilter.lowPass(9_200, DRIVE_RATE);
    private final BiquadFilter dcBlock = BiquadFilter.highPass(30, Pcm.RATE);
    private final BiquadFilter toneLow = BiquadFilter.lowPass(360, Pcm.RATE);
    private final BiquadFilter toneHigh = BiquadFilter.highPass(1_380, Pcm.RATE);
    private final BiquadFilter cabSmooth = BiquadFilter.lowPass(6_400, Pcm.RATE);

    private double prevInput, driveGain, toneMix, outLevel;
    private boolean moving;
    private int frame;

    public DistortionDsp() {
        preBite.setPeak(1_150, 0.9, 4.5, DRIVE_RATE);
        tune();
    }

    @Override
    public void configure(PedalState state) {
        for (int i = 0; i < 3; i++) {
            int v = state.value(i);
            if (target[i] != v) {
                target[i] = v;
                moving = true;
            }
        }
    }

    @Override
    public void process(double[] stereo) {
        if (moving && (frame++ & (CONTROL_INTERVAL - 1)) == 0) follow();
        double in = (stereo[0] + stereo[1]) * 0.5;
        double step = (in - prevInput) / OVERSAMPLE;
        double s = prevInput;
        double driven = 0.0;
        for (int i = 0; i < OVERSAMPLE; i++) {
            s += step;
            double x = preBite.next(preHp.next(s)) * driveGain;
            // Classic DS-1 hard silicon diode clip (sharp knee, bright odd-order crunch)
            double hard = Math.tanh(x * 1.45);
            double knee = MsMath.clamp(hard * 1.18, -0.78, 0.78);
            driven = aa2.next(aa1.next(0.68 * knee + 0.32 * hard));
        }
        prevInput = in;

        double cleanDc = dcBlock.next(driven);
        // Passive DS-1 seesaw tilt filter: blends low-pass (warm fat) & high-pass (cutting fizz)
        double lo = toneLow.next(cleanDc);
        double hi = toneHigh.next(cleanDc);
        double tilted = (1.0 - toneMix) * lo * 1.55 + toneMix * hi * 1.35 + 0.22 * cleanDc;
        double out = cabSmooth.next(tilted) * outLevel;
        double ax = Math.abs(out);
        if (ax > 0.85) out = Math.copySign(0.85 + (ax - 0.85) / (1.0 + (ax - 0.85) / 0.14), out);
        stereo[0] = out;
        stereo[1] = out;
    }

    private void follow() {
        moving = false;
        for (int i = 0; i < 3; i++) {
            double d = target[i] - pos[i];
            if (Math.abs(d) < 0.01) pos[i] = target[i];
            else {
                pos[i] += d * CONTROL_SLEW;
                moving = true;
            }
        }
        tune();
    }

    private void tune() {
        toneMix = pos[0] / 100.0;
        outLevel = 1.05 * Math.pow(pos[1] / 100.0, 1.45);
        double d = pos[2] / 100.0;
        driveGain = 2.8 + 38.0 * Math.pow(d, 1.75);
    }
}
