package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS MT-2 Metal Zone: 4x oversampled two-stage drive + active 3-band EQ with sweepable mid.
 * Controls: 0=LEVEL, 1=LOW, 2=HIGH, 3=MID_FREQ, 4=MIDDLE, 5=DIST (all 0..100).
 */
public final class MetalZoneDsp implements PedalDsp {
    private static final int OVERSAMPLE = 4;
    private static final int DRIVE_RATE = Pcm.RATE * OVERSAMPLE;
    private static final int CONTROL_INTERVAL = 32;
    private static final double CONTROL_SLEW = -Math.expm1(-CONTROL_INTERVAL / (.020 * Pcm.RATE));
    private static final int KNOB_COUNT = 6;

    private final double[] positions = {55, 50, 50, 50, 50, 55};
    private final int[] target = {55, 50, 50, 50, 50, 55};
    private final BiquadFilter inputCut = BiquadFilter.highPass(84, DRIVE_RATE);
    private final BiquadFilter presence = new BiquadFilter();
    private final BiquadFilter antialias = BiquadFilter.lowPass(8_400, DRIVE_RATE);
    private final BiquadFilter antialiasSecond = BiquadFilter.lowPass(8_400, DRIVE_RATE);
    private final BiquadFilter dcBlock = BiquadFilter.highPass(29, Pcm.RATE);
    private final BiquadFilter voice = BiquadFilter.lowPass(6_100, Pcm.RATE);
    private final BiquadFilter low = new BiquadFilter();
    private final BiquadFilter mid = new BiquadFilter();
    private final BiquadFilter high = new BiquadFilter();
    private double previousInput, firstGain, secondGain, level;
    private boolean moving;
    private int frame;

    public MetalZoneDsp() {
        presence.setPeak(785, 1.05, 6.5, DRIVE_RATE);
        tune();
    }

    public static double eqDb(double position) {
        return .30 * (position - 50);
    }

    public static double midHertz(double position) {
        return 200 * Math.pow(25, position / 100);
    }

    @Override
    public void configure(PedalState state) {
        for (int i = 0; i < KNOB_COUNT; i++) {
            int next = state.value(i);
            if (target[i] != next) {
                target[i] = next;
                moving = true;
            }
        }
    }

    @Override
    public void process(double[] stereo) {
        if (moving && (frame++ & (CONTROL_INTERVAL - 1)) == 0) followControls();
        double input = (stereo[0] + stereo[1]) * .5;
        double step = (input - previousInput) / OVERSAMPLE;
        double sample = previousInput;
        double driven = 0;
        for (int i = 0; i < OVERSAMPLE; i++) {
            sample += step;
            double shaped = presence.next(inputCut.next(sample)) * firstGain;
            double overdrive = shaped / (1 + .80 * Math.abs(shaped));
            double diode = MsMath.clamp(overdrive * secondGain, -1, 1);
            driven = antialiasSecond.next(antialias.next(diode * (1.5 - .5 * diode * diode)));
        }
        previousInput = input;
        double signal = level * high.next(mid.next(low.next(voice.next(dcBlock.next(driven)))));
        double excess = Math.abs(signal) - .82;
        double out = excess <= 0 ? signal : Math.copySign(.82 + excess / (1 + excess / .17), signal);
        stereo[0] = out;
        stereo[1] = out;
    }

    private void followControls() {
        moving = false;
        for (int i = 0; i < KNOB_COUNT; i++) {
            double diff = target[i] - positions[i];
            if (Math.abs(diff) < .010) {
                positions[i] = target[i];
            } else {
                positions[i] += diff * CONTROL_SLEW;
                moving = true;
            }
        }
        tune();
    }

    private void tune() {
        double drive = positions[5] / 100.0;
        firstGain = 1.25 + 3.9 * Math.pow(drive, 1.35);
        secondGain = 1.05 * Math.pow(22, drive);
        level = .96 * Math.pow(positions[0] / 100.0, 1.8);
        low.setShelf(118, eqDb(positions[1]), false, Pcm.RATE);
        mid.setPeak(midHertz(positions[3]), 1.20, eqDb(positions[4]), Pcm.RATE);
        high.setShelf(3_750, eqDb(positions[2]), true, Pcm.RATE);
    }
}
