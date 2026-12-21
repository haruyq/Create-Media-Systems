package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Electro-Harmonix Nano Big Muff Pi fuzz-sustainer (4x oversampled):
 * dual cascaded silicon clipping stages + iconic passive 1 kHz mid-scooped tilt tone stack.
 * Controls: 0=VOL (0..100), 1=TONE (0..100), 2=SUSTAIN (0..100).
 */
public final class BigMuffDsp implements PedalDsp {
    private static final int OVER = 4;
    private static final int OVER_RATE = Pcm.RATE * OVER;
    private static final double SMOOTH = -Math.expm1(-1.0 / (.015 * Pcm.RATE));

    private final BiquadFilter inHpL = BiquadFilter.highPass(55, OVER_RATE);
    private final BiquadFilter inHpR = BiquadFilter.highPass(55, OVER_RATE);
    private final BiquadFilter interLpL = BiquadFilter.lowPass(5_200, OVER_RATE);
    private final BiquadFilter interLpR = BiquadFilter.lowPass(5_200, OVER_RATE);
    private final BiquadFilter aaL = BiquadFilter.lowPass(16_000, OVER_RATE);
    private final BiquadFilter aaR = BiquadFilter.lowPass(16_000, OVER_RATE);

    // Classic Big Muff passive tone stack: 450 Hz LP vs 1.65 kHz HP creates the iconic 1 kHz mid scoop at noon!
    private final BiquadFilter bassPathL = BiquadFilter.lowPass(460, Pcm.RATE);
    private final BiquadFilter bassPathR = BiquadFilter.lowPass(460, Pcm.RATE);
    private final BiquadFilter trebPathL = BiquadFilter.highPass(1_650, Pcm.RATE);
    private final BiquadFilter trebPathR = BiquadFilter.highPass(1_650, Pcm.RATE);
    private final BiquadFilter cabLpL = BiquadFilter.lowPass(6_400, Pcm.RATE);
    private final BiquadFilter cabLpR = BiquadFilter.lowPass(6_400, Pcm.RATE);

    private double vol = .60, tone = .52, sustain = .70;
    private double volTarget = .60, toneTarget = .52, sustainTarget = .70;
    private double prevL, prevR;

    @Override
    public void configure(PedalState state) {
        volTarget = state.value(0) / 100.0;
        toneTarget = state.value(1) / 100.0;
        sustainTarget = state.value(2) / 100.0;
    }

    @Override
    public void process(double[] stereo) {
        vol += (volTarget - vol) * SMOOTH;
        tone += (toneTarget - tone) * SMOOTH;
        sustain += (sustainTarget - sustain) * SMOOTH;

        double drive1 = 4.5 + 32.0 * sustain;
        double drive2 = 3.2 + 12.0 * sustain;
        double inL = stereo[0], inR = stereo[1];
        double outL = 0, outR = 0;

        for (int s = 1; s <= OVER; s++) {
            double t = s / (double) OVER;
            double xL = inHpL.next(prevL + (inL - prevL) * t);
            double xR = inHpR.next(prevR + (inR - prevR) * t);

            // Dual cascading Big Muff silicon diode clipping stages for endless singing sustain
            double c1L = Math.tanh(xL * drive1);
            double c1R = Math.tanh(xR * drive1);
            double c2L = Math.tanh(interLpL.next(c1L) * drive2);
            double c2R = Math.tanh(interLpR.next(c1R) * drive2);

            outL = aaL.next(c2L);
            outR = aaR.next(c2R);
        }
        prevL = inL;
        prevR = inR;

        // Big Muff passive crossfade tone stack (massive bass left, singing razor treble right, scooped wall-of-sound middle)
        double loL = bassPathL.next(outL);
        double hiL = trebPathL.next(outL);
        double loR = bassPathR.next(outR);
        double hiR = trebPathR.next(outR);

        double toneOutL = cabLpL.next(loL * (1.0 - tone) * 1.25 + hiL * tone * 1.25);
        double toneOutR = cabLpR.next(loR * (1.0 - tone) * 1.25 + hiR * tone * 1.25);

        double outGain = 0.28 + 1.05 * vol;
        stereo[0] = toneOutL * outGain;
        stereo[1] = toneOutR * outGain;
    }

    public void reset() {
        inHpL.reset();
        inHpR.reset();
        interLpL.reset();
        interLpR.reset();
        aaL.reset();
        aaR.reset();
        bassPathL.reset();
        bassPathR.reset();
        trebPathL.reset();
        trebPathR.reset();
        cabLpL.reset();
        cabLpR.reset();
        prevL = 0;
        prevR = 0;
    }
}
