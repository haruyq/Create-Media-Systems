package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * ProCo RAT 2 Distortion (4x oversampled):
 * bass-tightened input + LM308 op-amp slew-rate limiting + hard silicon clipping
 * + iconic REVERSED high-cut FILTER (0% = wide-open bright, 100% = dark thick wooly).
 * Controls: 0=DISTORTION (0..100), 1=FILTER (0..100), 2=VOLUME (0..100).
 */
public final class RatDsp implements PedalDsp {
    private static final int OVER = 4;
    private static final int OVER_RATE = Pcm.RATE * OVER;
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private final BiquadFilter inHpL = BiquadFilter.highPass(135, OVER_RATE);
    private final BiquadFilter inHpR = BiquadFilter.highPass(135, OVER_RATE);
    private final BiquadFilter midPunchL = new BiquadFilter();
    private final BiquadFilter midPunchR = new BiquadFilter();
    private final BiquadFilter aaL = BiquadFilter.lowPass(17_000, OVER_RATE);
    private final BiquadFilter aaR = BiquadFilter.lowPass(17_000, OVER_RATE);
    private final BiquadFilter filterL = BiquadFilter.lowPass(3_200, Pcm.RATE);
    private final BiquadFilter filterR = BiquadFilter.lowPass(3_200, Pcm.RATE);

    private double dist = .65, filter = .45, volume = .60;
    private double distTarget = .65, filterTarget = .45, volumeTarget = .60;
    private double prevL, prevR;
    private double slewL, slewR;
    private int filterUpdate;

    public RatDsp() {
        // Signature RAT biting upper-mid snarl (~1.45 kHz)
        midPunchL.setPeak(1_450, 0.90, 5.5, OVER_RATE);
        midPunchR.setPeak(1_450, 0.90, 5.5, OVER_RATE);
    }

    @Override
    public void configure(PedalState state) {
        distTarget = state.value(0) / 100.0;
        filterTarget = state.value(1) / 100.0;
        volumeTarget = state.value(2) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        dist += (distTarget - dist) * SMOOTH;
        filter += (filterTarget - filter) * SMOOTH;
        volume += (volumeTarget - volume) * SMOOTH;

        if ((filterUpdate++ & 15) == 0) {
            // Reversed RAT FILTER knob: 0 = 12 kHz wide open, 100 = 680 Hz thick dark fuzz
            double cutoff = 12_000.0 * Math.pow(680.0 / 12_000.0, filter);
            filterL.setLowPass(cutoff, Pcm.RATE);
            filterR.setLowPass(cutoff, Pcm.RATE);
        }

        double gain = 2.8 + 42.0 * dist * dist;
        double maxSlew = 0.22 + 0.12 * (1.0 - dist);
        double inL = stereo[0], inR = stereo[1];
        double outL = 0, outR = 0;

        for (int s = 1; s <= OVER; s++) {
            double t = s / (double) OVER;
            double xL = midPunchL.next(inHpL.next(prevL + (inL - prevL) * t)) * gain;
            double xR = midPunchR.next(inHpR.next(prevR + (inR - prevR) * t)) * gain;

            // LM308 op-amp slew-rate limiting before hard silicon diode clipping
            double dL = MsMath.clamp(xL - slewL, -maxSlew, maxSlew);
            double dR = MsMath.clamp(xR - slewR, -maxSlew, maxSlew);
            slewL = MsMath.clamp(slewL + dL, -2.5, 2.5);
            slewR = MsMath.clamp(slewR + dR, -2.5, 2.5);

            outL = aaL.next(hardSiliconClip(slewL));
            outR = aaR.next(hardSiliconClip(slewR));
        }
        prevL = inL;
        prevR = inR;

        double outGain = 0.30 + 1.05 * volume;
        stereo[0] = filterL.next(outL) * outGain;
        stereo[1] = filterR.next(outR) * outGain;
    }

    private static double hardSiliconClip(double x) {
        double abs = Math.abs(x);
        if (abs <= 0.42) return x;
        return Math.copySign(0.42 + 0.36 * Math.tanh((abs - 0.42) * 3.2), x);
    }

    public void reset() {
        inHpL.reset();
        inHpR.reset();
        midPunchL.reset();
        midPunchR.reset();
        aaL.reset();
        aaR.reset();
        filterL.reset();
        filterR.reset();
        prevL = 0;
        prevR = 0;
        slewL = 0;
        slewR = 0;
    }
}
