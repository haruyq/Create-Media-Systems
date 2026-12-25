package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Arrays;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS DD-8 style Multi-Mode Stereo Digital Delay.
 * Controls: 0=E.LEVEL (0..100), 1=FEEDBACK (0..100), 2=TIME (0..100 -> 25..1000 ms),
 * 3=MODE (0..100 -> STANDARD / ANALOG / TAPE / WARM / MOD / SHIMMER / REVERSE).
 */
public final class DigitalDelayDsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.025 * Pcm.RATE));
    private static final int BUF_LEN = Pcm.RATE * 2; // 2.0 seconds stereo buffer

    private final double[] bufL = new double[BUF_LEN];
    private final double[] bufR = new double[BUF_LEN];
    private final BiquadFilter lpL = BiquadFilter.lowPass(5_500, Pcm.RATE);
    private final BiquadFilter lpR = BiquadFilter.lowPass(5_500, Pcm.RATE);
    private final BiquadFilter hpL = BiquadFilter.highPass(95, Pcm.RATE);
    private final BiquadFilter hpR = BiquadFilter.highPass(95, Pcm.RATE);

    private double level = .50, feedback = .42, timeSec = .36;
    private double levelTarget = .50, feedbackTarget = .42, timeTarget = .36;
    private int mode;
    private int lastMode = -1;
    private int cursor;
    private double lfoPhase;
    private double shimmerPhase;
    private double reversePhase;

    public static double timeMs(int knob) {
        return 25.0 * Math.pow(40.0, knob / 100.0);
    }

    public static int modeIndex(int knob) {
        return MsMath.clamp(knob * 7 / 101, 0, 6);
    }

    public static String modeName(int knob) {
        return switch (modeIndex(knob)) {
            case 0 -> "STANDARD";
            case 1 -> "ANALOG";
            case 2 -> "TAPE";
            case 3 -> "WARM";
            case 4 -> "MOD";
            case 5 -> "SHIMMER";
            default -> "REVERSE";
        };
    }

    @Override
    public void configure(PedalState state) {
        levelTarget = state.value(0) / 100.0;
        feedbackTarget = state.value(1) / 100.0;
        timeTarget = timeMs(state.value(2)) * 0.001;
        mode = modeIndex(state.value(3));
        if (mode != lastMode) {
            lastMode = mode;
            double cutoff = switch (mode) {
                case 1 -> 2_100; // ANALOG BBD dark rolloff
                case 2 -> 3_400; // TAPE warm rolloff
                case 3 -> 4_400; // WARM gentle rolloff
                case 5 -> 7_800; // SHIMMER sparkling air
                default -> 11_000;
            };
            lpL.setLowPass(cutoff, Pcm.RATE);
            lpR.setLowPass(cutoff, Pcm.RATE);
        }
    }

    @Override
    public void process(double[] stereo) {
        level += (levelTarget - level) * SMOOTH;
        feedback += (feedbackTarget - feedback) * SMOOTH;
        timeSec += (timeTarget - timeSec) * SMOOTH;

        double lfoRate = mode == 2 ? 1.8 : 0.75;
        lfoPhase += lfoRate / Pcm.RATE;
        if (lfoPhase >= 1.0) lfoPhase -= 1.0;

        double modDepthSec = switch (mode) {
            case 2 -> 0.0022; // Tape wow & flutter
            case 4 -> 0.0038; //Lush modulated repeats
            default -> 0.0;
        };
        double modL = modDepthSec * Math.sin(2.0 * Math.PI * lfoPhase);
        double modR = modDepthSec * Math.sin(2.0 * Math.PI * (lfoPhase + 0.25));

        double dSecL = MsMath.clamp(timeSec + modL, 0.015, 1.85);
        double dSecR = MsMath.clamp(timeSec * (mode == 0 || mode == 4 ? 1.018 : 1.008) + modR, 0.015, 1.85);

        double wetL, wetR;
        if (mode == 6) {
            // Dual-windowed smooth reverse delay
            double winSamples = Math.max(1024.0, timeSec * Pcm.RATE);
            reversePhase += 2.0 / winSamples;
            if (reversePhase >= 1.0) reversePhase -= 1.0;
            double p1 = reversePhase;
            double p2 = p1 + 0.5;
            if (p2 >= 1.0) p2 -= 1.0;
            double w1 = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * p1);
            double w2 = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * p2);
            double tap1 = 64.0 + p1 * winSamples;
            double tap2 = 64.0 + p2 * winSamples;
            wetL = tapSamples(bufL, tap1) * w1 + tapSamples(bufL, tap2) * w2;
            wetR = tapSamples(bufR, tap1 * 1.01) * w1 + tapSamples(bufR, tap2 * 1.01) * w2;
        } else {
            wetL = tapSamples(bufL, dSecL * Pcm.RATE);
            wetR = tapSamples(bufR, dSecR * Pcm.RATE);
        }

        if (mode == 5) {
            // Shimmer octave-up dual-grain pitch tap blended into the delay trail
            double grainLen = 2200.0;
            shimmerPhase += 1.0 / grainLen;
            if (shimmerPhase >= 1.0) shimmerPhase -= 1.0;
            double p1 = shimmerPhase;
            double p2 = p1 + 0.5;
            if (p2 >= 1.0) p2 -= 1.0;
            double w1 = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * p1);
            double w2 = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * p2);
            double base = dSecL * Pcm.RATE;
            double octL = tapSamples(bufL, base + (1.0 - p1) * grainLen) * w1
                    + tapSamples(bufL, base + (1.0 - p2) * grainLen) * w2;
            double octR = tapSamples(bufR, base + (1.0 - p1) * grainLen) * w1
                    + tapSamples(bufR, base + (1.0 - p2) * grainLen) * w2;
            wetL = wetL * 0.65 + octL * 0.45;
            wetR = wetR * 0.65 + octR * 0.45;
        }

        double fb = Math.min(0.88, feedback * 0.90);
        double fL = lpL.next(hpL.next(wetL));
        double fR = lpR.next(hpR.next(wetR));
        if (mode == 1 || mode == 2) {
            fL = Math.tanh(fL * 1.25) / 1.25;
            fR = Math.tanh(fR * 1.25) / 1.25;
        }
        bufL[cursor] = Math.tanh((stereo[0] + fL * fb) * 0.85) / 0.85;
        bufR[cursor] = Math.tanh((stereo[1] + fR * fb) * 0.85) / 0.85;
        if (++cursor == BUF_LEN) cursor = 0;

        double wetGain = level * 0.95;
        stereo[0] += wetL * wetGain;
        stereo[1] += wetR * wetGain;
    }

    private double tapSamples(double[] buf, double delaySamples) {
        double d = MsMath.clamp(delaySamples, 1.0, BUF_LEN - 2.0);
        double read = cursor - d;
        if (read < 0) read += BUF_LEN;
        int i0 = (int) read;
        int i1 = i0 + 1 == BUF_LEN ? 0 : i0 + 1;
        double frac = read - i0;
        return buf[i0] + (buf[i1] - buf[i0]) * frac;
    }

    public void reset() {
        Arrays.fill(bufL, 0);
        Arrays.fill(bufR, 0);
        lpL.reset();
        lpR.reset();
        hpL.reset();
        hpR.reset();
        cursor = 0;
        lfoPhase = 0;
        shimmerPhase = 0;
        reversePhase = 0;
    }
}
