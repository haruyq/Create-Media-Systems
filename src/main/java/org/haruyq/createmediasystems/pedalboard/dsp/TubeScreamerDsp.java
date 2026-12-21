package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Ibanez TS-9 Tube Screamer: 4x oversampled JRC4558 symmetrical soft-clipping feedback loop
 * with authentic 720 Hz pre-clip bass roll-off (classic mid-hump), clean-signal unity blend inside
 * the clipping loop for crisp pick articulation, and active tone contour.
 * Controls: 0=DRIVE (0..100), 1=TONE (0..100), 2=LEVEL (0..100).
 */
public final class TubeScreamerDsp implements PedalDsp {
    private static final int OVERSAMPLE = 4;
    private static final int DRIVE_RATE = Pcm.RATE * OVERSAMPLE;
    private static final int CONTROL_INTERVAL = 32;
    private static final double CONTROL_SLEW = -Math.expm1(-CONTROL_INTERVAL / (.018 * Pcm.RATE));

    private final double[] pos = {55, 55, 65};
    private final int[] target = {55, 55, 65};
    private final BiquadFilter inputHp = BiquadFilter.highPass(95, DRIVE_RATE);
    private final BiquadFilter midHp = BiquadFilter.highPass(720, DRIVE_RATE);
    private final BiquadFilter preLp = BiquadFilter.lowPass(4_500, DRIVE_RATE);
    private final BiquadFilter aa = BiquadFilter.lowPass(8_800, DRIVE_RATE);
    private final BiquadFilter dcBlock = BiquadFilter.highPass(28, Pcm.RATE);
    private final BiquadFilter toneLp = new BiquadFilter();
    private final BiquadFilter midPeak = new BiquadFilter();

    private double prevInput, driveGain, outLevel;
    private boolean moving;
    private int frame;

    public TubeScreamerDsp() {
        midPeak.setPeak(820, 0.85, 3.2, Pcm.RATE);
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
            // Authentic TS-9 topology: only frequencies above ~720 Hz enter the symmetrical diode feedback clipper,
            // summed with unity clean signal so pick attack stays punchy and singing mid-hump emerges naturally!
            double midBand = preLp.next(midHp.next(clean));
            double clipped = 0.62 * Math.tanh(midBand * driveGain);
            driven = aa.next(0.42 * clean + 0.92 * clipped);
        }
        prevInput = in;

        double shaped = midPeak.next(toneLp.next(dcBlock.next(driven)));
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
        double d = pos[0] / 100.0;
        driveGain = 1.6 + 24.0 * Math.pow(d, 1.55);
        double t = pos[1] / 100.0;
        toneLp.setLowPass(850.0 * Math.pow(4.8, t), Pcm.RATE);
        outLevel = 1.30 * Math.pow(pos[2] / 100.0, 1.30);
    }
}
