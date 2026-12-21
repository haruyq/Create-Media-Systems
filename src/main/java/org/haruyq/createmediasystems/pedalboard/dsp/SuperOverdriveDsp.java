package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * BOSS SD-1 Super OverDrive: 4x oversampled ASYMMETRICAL 3-diode clipping circuit.
 * Generates warm even-order tube-like harmonics and crisp upper-mid bite distinct from the symmetrical TS-9.
 * Controls: 0=LEVEL (0..100), 1=TONE (0..100), 2=DRIVE (0..100).
 */
public final class SuperOverdriveDsp implements PedalDsp {
    private static final int OVERSAMPLE = 4;
    private static final int DRIVE_RATE = Pcm.RATE * OVERSAMPLE;
    private static final int CONTROL_INTERVAL = 32;
    private static final double CONTROL_SLEW = -Math.expm1(-CONTROL_INTERVAL / (.018 * Pcm.RATE));

    private final double[] pos = {65, 55, 60};
    private final int[] target = {65, 55, 60};
    private final BiquadFilter inputHp = BiquadFilter.highPass(105, DRIVE_RATE);
    private final BiquadFilter midHp = BiquadFilter.highPass(580, DRIVE_RATE);
    private final BiquadFilter preBite = new BiquadFilter();
    private final BiquadFilter aa = BiquadFilter.lowPass(9_100, DRIVE_RATE);
    private final BiquadFilter dcBlock = BiquadFilter.highPass(30, Pcm.RATE);
    private final BiquadFilter toneLp = new BiquadFilter();
    private final BiquadFilter tonePresence = new BiquadFilter();

    private double prevInput, driveGain, outLevel;
    private boolean moving;
    private int frame;

    public SuperOverdriveDsp() {
        preBite.setPeak(1_250, 0.9, 3.6, DRIVE_RATE);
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
            double clean = inputHp.next(s);
            double x = preBite.next(midHp.next(clean)) * driveGain;
            // Iconic BOSS SD-1 3-diode asymmetrical clipping: 2 diodes on +half, 1 diode on -half -> even-order harmonics!
            double asym = x >= 0.0
                    ? 0.78 * Math.tanh(x * 0.85)
                    : 0.48 * Math.tanh(x * 1.45);
            driven = aa.next(0.32 * clean + 0.98 * asym);
        }
        prevInput = in;

        double shaped = tonePresence.next(toneLp.next(dcBlock.next(driven)));
        double out = shaped * outLevel;
        double ax = Math.abs(out);
        if (ax > 0.88) out = Math.copySign(0.88 + (ax - 0.88) / (1.0 + (ax - 0.88) / 0.11), out);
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
        outLevel = 1.28 * Math.pow(pos[0] / 100.0, 1.30);
        double t = pos[1] / 100.0;
        toneLp.setLowPass(1_050.0 * Math.pow(4.6, t), Pcm.RATE);
        tonePresence.setShelf(2_400.0, (t - 0.45) * 7.5, true, Pcm.RATE);
        double d = pos[2] / 100.0;
        driveGain = 1.9 + 28.0 * Math.pow(d, 1.55);
    }
}
