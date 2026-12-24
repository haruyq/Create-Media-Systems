package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Arrays;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * BOSS RV-6 style Studio Stereo Reverb (8 parallel damped comb filters + 4 series all-pass diffusers + pre-delay).
 * Controls: 0=E.LEVEL (0..100), 1=TONE (0..100), 2=TIME (0..100),
 * 3=MODE (0..100 -> ROOM / HALL / PLATE / SPRING / MODULATE / SHIMMER).
 */
public final class ReverbDsp implements PedalDsp {
    private static final double SMOOTH = -Math.expm1(-1.0 / (.020 * Pcm.RATE));
    // Classic prime-ratio stereo comb & all-pass lengths scaled for 48 kHz
    private static final int[] COMB_L = {1217, 1291, 1399, 1483, 1559, 1637, 1709, 1777};
    private static final int[] COMB_R = {1237, 1319, 1423, 1511, 1583, 1663, 1733, 1801};
    private static final int[] AP_L = {241, 373, 479, 607};
    private static final int[] AP_R = {257, 389, 499, 631};
    private static final int PRE_MAX = Pcm.RATE / 10; // up to 100 ms pre-delay

    private final double[][] combBufL = new double[COMB_L.length][];
    private final double[][] combBufR = new double[COMB_R.length][];
    private final int[] combIdxL = new int[COMB_L.length];
    private final int[] combIdxR = new int[COMB_R.length];
    private final double[] combLpL = new double[COMB_L.length];
    private final double[] combLpR = new double[COMB_R.length];

    private final double[][] apBufL = new double[AP_L.length][];
    private final double[][] apBufR = new double[AP_R.length][];
    private final int[] apIdxL = new int[AP_L.length];
    private final int[] apIdxR = new int[AP_R.length];

    private final double[] preBuf = new double[PRE_MAX];
    private int preIdx;
    private final BiquadFilter toneL = BiquadFilter.lowPass(6_500, Pcm.RATE);
    private final BiquadFilter toneR = BiquadFilter.lowPass(6_500, Pcm.RATE);
    private final BiquadFilter hpWetL = BiquadFilter.highPass(110, Pcm.RATE);
    private final BiquadFilter hpWetR = BiquadFilter.highPass(110, Pcm.RATE);

    private double level = .45, tone = .55, time = .55;
    private double levelTarget = .45, toneTarget = .55, timeTarget = .55;
    private int mode = 1; // HALL default
    private double modPhase;
    private int toneUpdate;

    public ReverbDsp() {
        for (int i = 0; i < COMB_L.length; i++) {
            combBufL[i] = new double[COMB_L[i]];
            combBufR[i] = new double[COMB_R[i]];
        }
        for (int i = 0; i < AP_L.length; i++) {
            apBufL[i] = new double[AP_L[i]];
            apBufR[i] = new double[AP_R[i]];
        }
    }

    public static int modeIndex(int knob) {
        return MsMath.clamp(knob * 6 / 101, 0, 5);
    }

    public static String modeName(int knob) {
        return switch (modeIndex(knob)) {
            case 0 -> "ROOM";
            case 1 -> "HALL";
            case 2 -> "PLATE";
            case 3 -> "SPRING";
            case 4 -> "MODULATE";
            default -> "SHIMMER";
        };
    }

    @Override
    public void configure(PedalState state) {
        levelTarget = state.value(0) / 100.0;
        toneTarget = state.value(1) / 100.0;
        timeTarget = state.value(2) / 100.0;
        mode = modeIndex(state.value(3));
    }

    @Override
    public void process(double[] stereo) {
        level += (levelTarget - level) * SMOOTH;
        tone += (toneTarget - tone) * SMOOTH;
        time += (timeTarget - time) * SMOOTH;

        if ((toneUpdate++ & 31) == 0) {
            double cutoff = 1_400.0 * Math.pow(9.5, tone);
            if (mode == 3) cutoff = Math.min(cutoff, 4_800.0); // Vintage spring warmth
            if (mode == 5) cutoff = Math.max(cutoff, 6_500.0); // Shimmer air
            toneL.setLowPass(cutoff, Pcm.RATE);
            toneR.setLowPass(cutoff, Pcm.RATE);
        }

        double mono = 0.5 * (stereo[0] + stereo[1]);
        preBuf[preIdx] = mono;
        int preDelay = switch (mode) {
            case 0 -> 240;  // ROOM: 5 ms
            case 1 -> 1200; // HALL: 25 ms
            case 2 -> 480;  // PLATE: 10 ms
            case 3 -> 160;  // SPRING: 3 ms
            case 4 -> 960;  // MODULATE: 20 ms
            default -> 1440; // SHIMMER: 30 ms
        };
        int readPre = preIdx - preDelay;
        if (readPre < 0) readPre += PRE_MAX;
        double feed = preBuf[readPre] * 0.24;
        if (++preIdx == PRE_MAX) preIdx = 0;

        // Mode-specific decay feedback & high-frequency damping
        double fbBase = switch (mode) {
            case 0 -> 0.64 + 0.22 * time; // Tight room
            case 1 -> 0.74 + 0.20 * time; // Spacious concert hall
            case 2 -> 0.72 + 0.21 * time; // Bright metallic studio plate
            case 3 -> 0.68 + 0.21 * time; // Twangy surf spring
            case 4 -> 0.76 + 0.19 * time; // Lush modulated tail
            default -> 0.79 + 0.16 * time; // Ambient shimmer
        };
        double damp = switch (mode) {
            case 2 -> 0.12 + 0.28 * (1.0 - tone);
            case 5 -> 0.10 + 0.22 * (1.0 - tone);
            default -> 0.18 + 0.52 * (1.0 - tone);
        };

        modPhase += (mode == 4 ? 0.65 : 1.1) / Pcm.RATE;
        if (modPhase >= 1.0) modPhase -= 1.0;
        double mod = mode == 4 ? 0.045 * Math.sin(2.0 * Math.PI * modPhase) : 0.0;

        double accL = 0, accR = 0;
        int activeCombs = mode == 3 ? 4 : COMB_L.length; // Spring uses fewer resonant modes for metallic drip!
        for (int i = 0; i < activeCombs; i++) {
            double outL = combBufL[i][combIdxL[i]];
            combLpL[i] = outL * (1.0 - damp) + combLpL[i] * damp;
            combBufL[i][combIdxL[i]] = feed + combLpL[i] * Math.min(0.955, fbBase + (i % 2 == 0 ? mod : -mod));
            if (++combIdxL[i] == combBufL[i].length) combIdxL[i] = 0;
            accL += outL;

            double outR = combBufR[i][combIdxR[i]];
            combLpR[i] = outR * (1.0 - damp) + combLpR[i] * damp;
            combBufR[i][combIdxR[i]] = feed + combLpR[i] * Math.min(0.955, fbBase - (i % 2 == 0 ? mod : -mod));
            if (++combIdxR[i] == combBufR[i].length) combIdxR[i] = 0;
            accR += outR;
        }
        if (mode == 3) {
            accL *= 1.55;
            accR *= 1.55;
        }

        // Series all-pass diffusion network
        double apGain = mode == 3 ? 0.62 : 0.50;
        for (int i = 0; i < AP_L.length; i++) {
            double bufOutL = apBufL[i][apIdxL[i]];
            double nextL = bufOutL - accL;
            apBufL[i][apIdxL[i]] = accL + bufOutL * apGain;
            if (++apIdxL[i] == apBufL[i].length) apIdxL[i] = 0;
            accL = nextL;

            double bufOutR = apBufR[i][apIdxR[i]];
            double nextR = bufOutR - accR;
            apBufR[i][apIdxR[i]] = accR + bufOutR * apGain;
            if (++apIdxR[i] == apBufR[i].length) apIdxR[i] = 0;
            accR = nextR;
        }

        double wetL = toneL.next(hpWetL.next(accL));
        double wetR = toneR.next(hpWetR.next(accR));
        if (mode == 5) {
            // Subtle harmonic octave sparkle on shimmer tails
            double rectL = Math.abs(wetL) * 0.55;
            double rectR = Math.abs(wetR) * 0.55;
            wetL = wetL * 0.85 + rectL * 0.35;
            wetR = wetR * 0.85 + rectR * 0.35;
        }

        double wetMix = level * 1.15;
        stereo[0] += wetL * wetMix;
        stereo[1] += wetR * wetMix;
    }

    public void reset() {
        for (double[] b : combBufL) Arrays.fill(b, 0);
        for (double[] b : combBufR) Arrays.fill(b, 0);
        for (double[] b : apBufL) Arrays.fill(b, 0);
        for (double[] b : apBufR) Arrays.fill(b, 0);
        Arrays.fill(combLpL, 0);
        Arrays.fill(combLpR, 0);
        Arrays.fill(preBuf, 0);
        toneL.reset();
        toneR.reset();
        hpWetL.reset();
        hpWetR.reset();
        preIdx = 0;
    }
}
