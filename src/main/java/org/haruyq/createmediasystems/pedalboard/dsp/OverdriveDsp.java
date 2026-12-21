package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * BOSS OD-3 OverDrive: 4x oversampled dual-stage full-range JFET/soft-clipping overdrive.
 * Preserves rich low-end body and touch-responsive amp-like compression without aggressive bass cut.
 * Controls: 0=LEVEL (0..100), 1=TONE (0..100), 2=DRIVE (0..100).
 */
public final class OverdriveDsp implements PedalDsp {
    private static final int OVERSAMPLE = 4;
    private static final int DRIVE_RATE = Pcm.RATE * OVERSAMPLE;
    private static final int CONTROL_INTERVAL = 32;
    private static final double CONTROL_SLEW = -Math.expm1(-CONTROL_INTERVAL / (.018 * Pcm.RATE));

    private final double[] pos = {60, 55, 60};
    private final int[] target = {60, 55, 60};
    private final BiquadFilter preHp = BiquadFilter.highPass(62, DRIVE_RATE);
    private final BiquadFilter warmth = new BiquadFilter();
    private final BiquadFilter aa = BiquadFilter.lowPass(9_000, DRIVE_RATE);
    private final BiquadFilter dcBlock = BiquadFilter.highPass(26, Pcm.RATE);
    private final BiquadFilter toneLp = new BiquadFilter();
    private final BiquadFilter toneShelf = new BiquadFilter();

    private double prevInput, stage1Gain, stage2Gain, outLevel;
    private boolean moving;
    private int frame;

    public OverdriveDsp() {
        warmth.setShelf(240, 2.2, false, DRIVE_RATE);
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
            // Dual-stage warm soft saturation preserving full-range bass & picking dynamics
            double x1 = warmth.next(preHp.next(s)) * stage1Gain;
            double s1 = Math.tanh(x1 + 0.10 * x1 * x1);
            double x2 = s1 * stage2Gain;
            double s2 = x2 / Math.sqrt(1.0 + x2 * x2);
            driven = aa.next(s2);
        }
        prevInput = in;

        double shaped = toneShelf.next(toneLp.next(dcBlock.next(driven)));
        double out = shaped * outLevel;
        double ax = Math.abs(out);
        if (ax > 0.86) out = Math.copySign(0.86 + (ax - 0.86) / (1.0 + (ax - 0.86) / 0.13), out);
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
        outLevel = 1.15 * Math.pow(pos[0] / 100.0, 1.35);
        double t = pos[1] / 100.0;
        toneLp.setLowPass(1_400.0 * Math.pow(4.6, t), Pcm.RATE);
        toneShelf.setShelf(2_100.0, (t - 0.5) * 9.0, true, Pcm.RATE);
        double d = pos[2] / 100.0;
        stage1Gain = 1.35 + 4.8 * Math.pow(d, 1.25);
        stage2Gain = 1.15 + 3.4 * Math.pow(d, 1.35);
    }
}
