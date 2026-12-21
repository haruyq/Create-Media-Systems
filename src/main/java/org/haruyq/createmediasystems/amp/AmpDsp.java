package org.haruyq.createmediasystems.amp;

import java.util.Arrays;
import org.haruyq.createmediasystems.amp.nam.CabinetIrConvolver;
import org.haruyq.createmediasystems.amp.nam.NamAssetLibrary;
import org.haruyq.createmediasystems.amp.nam.NamModel;
import org.haruyq.createmediasystems.pedalboard.dsp.BiquadFilter;
import org.haruyq.createmediasystems.playback.Pcm;
import org.jetbrains.annotations.Nullable;

/**
 * Real-time 48 kHz audio-thread DSP processors for Guitar Amp Preamp (NAM + input sensitivity + Bright + Gain + Tone Stack),
 * Power Amp / Built-in Amp Effects (Presence, Resonance, Sag, Solo boost, JC-120 stereo BBD Chorus/Vibrato & Spring Reverb,
 * Fender Twin Reverb tube Spring Reverb & Opto-Tremolo, Standby smooth mute), and Cabinet IR Convolution.
 * <p>
 * Splitting Preamp and PowerAmp into separate stages lets real external FX Loop pedalboards run cleanly BETWEEN
 * Preamp and PowerAmp, exactly like real hardware!
 */
public final class AmpDsp {
    private static final int RATE_INT = Pcm.RATE; // 48,000 Hz
    private static final double RATE = Pcm.RATE; // 48,000 Hz
    private static final double PARAM_SMOOTH = -Math.expm1(-1.0 / (0.015 * RATE));
    private static final int NAM_CROSSFADE = Pcm.RATE / 40; // 25 ms click-free NAM channel/model crossfade

    private AmpDsp() {
    }

    // ==================== 1. Preamp Stage (Input -> Bright -> Gain -> NAM -> Tone Stack) ====================

    public static final class PreampStage {
        private final AmpSpec spec;
        private final String inputJack;
        private final BiquadFilter brightShelf = new BiquadFilter();
        private final BiquadFilter lowShelf = new BiquadFilter();
        private final BiquadFilter midPeak = new BiquadFilter();
        private final BiquadFilter highShelf = new BiquadFilter();
        private final BiquadFilter dcBlock = BiquadFilter.highPass(20.0, RATE_INT);

        private String activeNamKey = "";
        @Nullable private NamModel.Instance nam;
        @Nullable private NamModel.Instance prevNam;
        private float namNormGain = 1.0f;
        private float prevNamNormGain = 1.0f;
        private int crossfadeRem = 0;

        // Smoothed scalars
        private double drive = 1.0, driveTarget = 1.0;
        private double jcDist = 0.0, jcDistTarget = 0.0;
        private double active = 1.0, activeTarget = 1.0;
        private int lastEqHash = Integer.MIN_VALUE;

        // Reusable zero-GC block buffers
        private float[] monoIn = new float[2048];
        private float[] monoOut = new float[2048];
        private float[] prevOut = new float[2048];

        public PreampStage(AmpSpec spec, String inputJack, AmpState initial) {
            this.spec = spec;
            this.inputJack = inputJack;
            configure(initial);
            this.drive = driveTarget;
            this.jcDist = jcDistTarget;
            this.active = activeTarget;
            this.crossfadeRem = 0;
            this.prevNam = null;
        }

        public void configure(AmpState state) {
            activeTarget = spec.isPlayReady(state) ? 1.0 : 0.0;

            // Load / hot-swap NAM model if channel or user override changed
            String wantedNam = spec.resolvedNamId(state);
            if (!wantedNam.equals(activeNamKey)) {
                NamModel loaded = NamAssetLibrary.getNam(wantedNam);
                if (loaded != null) {
                    prevNam = nam;
                    prevNamNormGain = namNormGain;
                    nam = loaded.createInstance(2048);
                    namNormGain = computeAmpNormGain(loaded);
                    crossfadeRem = prevNam != null ? NAM_CROSSFADE : 0;
                    activeNamKey = wantedNam;
                }
            }

            // Input jack sensitivity (JCM800 High vs Low, JC-120 High vs Low)
            double jackGain = "low".equals(inputJack) ? 0.50 : ("high".equals(inputJack) ? 1.35 : 1.0);
            if (spec.id.equals(AmpRegistry.ROLAND_JC_120_ID)) {
                double vol = norm(state, "volume");
                driveTarget = jackGain * (0.45 + 0.95 * vol);
                jcDistTarget = norm(state, "distortion");
            } else if (spec.id.equals(AmpRegistry.FENDER_TWIN_REVERB_ID)) {
                double vol = norm(state, "volume");
                driveTarget = jackGain * (0.35 + 1.65 * vol * vol + 0.45 * vol);
                jcDistTarget = 0.0;
            } else if (spec.id.equals(AmpRegistry.MARSHALL_JCM800_ID)) {
                double preamp = norm(state, "preamp");
                driveTarget = jackGain * (0.28 + 2.45 * preamp * preamp + 0.45 * preamp);
                jcDistTarget = 0.0;
            } else if (spec.id.equals(AmpRegistry.MESA_DUAL_RECTIFIER_ID)) {
                double gain = norm(state, "gain");
                boolean spongy = value(state, "bold_spongy") == 0;
                driveTarget = jackGain * (0.30 + 2.35 * gain * gain + 0.50 * gain) * (spongy ? 0.86 : 1.05);
                jcDistTarget = 0.0;
            } else { // EVH 5150III
                double gain = norm(state, "gain");
                driveTarget = jackGain * (0.32 + 2.40 * gain * gain + 0.50 * gain);
                jcDistTarget = 0.0;
            }

            // Update passive/active tone stack filters only when EQ knobs change
            int b = eqValue(state, "bass", "low");
            int m = eqValue(state, "middle", "mid");
            int t = eqValue(state, "treble", "high");
            int bright = value(state, "bright");
            int hash = b * 10201 + m * 101 + t + bright * 1_000_000;
            if (hash != lastEqHash) {
                lastEqHash = hash;
                double bNorm = (b - 50) / 50.0;
                double mNorm = (m - 50) / 50.0;
                double tNorm = (t - 50) / 50.0;
                brightShelf.setShelf(3_400, bright != 0 ? 5.2 : 0.0, true, RATE_INT);
                if (spec.id.equals(AmpRegistry.FENDER_TWIN_REVERB_ID)) {
                    lowShelf.setShelf(115, bNorm * 9.0, false, RATE_INT);
                    midPeak.setPeak(480, 0.95, mNorm * 8.0 - 2.2, RATE_INT);
                    highShelf.setShelf(2_400, tNorm * 10.0, true, RATE_INT);
                } else if (spec.id.equals(AmpRegistry.MARSHALL_JCM800_ID)) {
                    lowShelf.setShelf(130, bNorm * 8.5, false, RATE_INT);
                    midPeak.setPeak(720, 0.85, mNorm * 9.5 + 1.2, RATE_INT);
                    highShelf.setShelf(2_700, tNorm * 9.5, true, RATE_INT);
                } else if (spec.id.equals(AmpRegistry.MESA_DUAL_RECTIFIER_ID)) {
                    lowShelf.setShelf(105, bNorm * 10.5, false, RATE_INT);
                    midPeak.setPeak(640, 0.90, mNorm * 10.5, RATE_INT);
                    highShelf.setShelf(2_900, tNorm * 10.0, true, RATE_INT);
                } else if (spec.id.equals(AmpRegistry.EVH_5150III_ID)) {
                    lowShelf.setShelf(110, bNorm * 9.5, false, RATE_INT);
                    midPeak.setPeak(780, 0.92, mNorm * 9.5, RATE_INT);
                    highShelf.setShelf(2_800, tNorm * 9.5, true, RATE_INT);
                } else { // JC-120
                    lowShelf.setShelf(120, bNorm * 8.5, false, RATE_INT);
                    midPeak.setPeak(820, 0.85, mNorm * 8.0, RATE_INT);
                    highShelf.setShelf(3_100, tNorm * 9.5, true, RATE_INT);
                }
            }
        }

        public void processBlock(float[] left, float[] right, int frames) {
            if (monoIn.length < frames) {
                monoIn = new float[frames];
                monoOut = new float[frames];
                prevOut = new float[frames];
            }

            // 1. Pre-NAM: sum stereo input to mono guitar jack + Bright switch + Gain drive + optional JC-120 distortion
            for (int i = 0; i < frames; i++) {
                drive += (driveTarget - drive) * PARAM_SMOOTH;
                jcDist += (jcDistTarget - jcDist) * PARAM_SMOOTH;
                double x = 0.5 * (left[i] + right[i]);
                x = brightShelf.next(x) * drive;
                if (jcDist > 0.005) {
                    double d = 1.0 + jcDist * 14.0;
                    double clipped = Math.tanh(x * d) / (0.65 + 0.35 * Math.tanh(d * 0.4));
                    x = x * (1.0 - jcDist) + clipped * jcDist * 0.85;
                }
                monoIn[i] = (float) Math.clamp(x, -2.5, 2.5);
            }

            // 2. Neural Amp Modeler block inference (zero-allocation WaveNet/LSTM/ConvNet/Linear!)
            if (nam != null) {
                nam.process(monoIn, monoOut, frames);
                if (crossfadeRem > 0 && prevNam != null) {
                    prevNam.process(monoIn, prevOut, frames);
                    for (int i = 0; i < frames; i++) {
                        float cur = monoOut[i] * namNormGain;
                        if (crossfadeRem > 0) {
                            float t = crossfadeRem / (float) NAM_CROSSFADE;
                            float old = prevOut[i] * prevNamNormGain;
                            monoOut[i] = cur + t * (old - cur);
                            crossfadeRem--;
                        } else {
                            monoOut[i] = cur;
                        }
                    }
                    if (crossfadeRem == 0) prevNam = null;
                } else {
                    for (int i = 0; i < frames; i++) monoOut[i] *= namNormGain;
                }
            } else {
                System.arraycopy(monoIn, 0, monoOut, 0, frames);
            }

            // 3. Post-NAM Tone Stack (Bass / Mid / Treble) + DC block + Standby/Power mute
            for (int i = 0; i < frames; i++) {
                active += (activeTarget - active) * PARAM_SMOOTH;
                double y = highShelf.next(midPeak.next(lowShelf.next(monoOut[i])));
                y = dcBlock.next(y) * active;
                float out = (float) Math.clamp(y, -1.8, 1.8);
                left[i] = out;
                right[i] = out;
            }
        }

        private static float computeAmpNormGain(NamModel model) {
            if (!model.metadata().hasLoudness()) return 1.0f;
            // Calibrate model RMS to -12 dB stage reference so clean & high-gain captures balance nicely.
            double db = Math.clamp(-12.0 - model.metadata().loudnessDb(), -12.0, 12.0);
            return (float) Math.pow(10.0, db / 20.0);
        }

        private int value(AmpState state, String name) {
            int idx = spec.controlIndex(name);
            return idx >= 0 ? state.value(idx) : 0;
        }

        private int eqValue(AmpState state, String a, String b) {
            int idx = spec.controlIndex(a);
            if (idx < 0) idx = spec.controlIndex(b);
            return idx >= 0 ? state.value(idx) : 50;
        }

        private double norm(AmpState state, String name) {
            int idx = spec.controlIndex(name);
            return idx >= 0 ? spec.controls.get(idx).normalized(state.value(idx)) : 0.5;
        }
    }

    // ==================== 2. Power Amp & Built-In Amp Effects Stage (Post-FX-Loop) ====================

    public static final class PowerAmpStage {
        private final AmpSpec spec;
        private final boolean hasVibratoChannel;

        private final BiquadFilter presenceL = new BiquadFilter();
        private final BiquadFilter presenceR = new BiquadFilter();
        private final BiquadFilter resonanceL = new BiquadFilter();
        private final BiquadFilter resonanceR = new BiquadFilter();
        private int lastPowerEqHash = Integer.MIN_VALUE;

        // JC-120 True Stereo BBD Chorus/Vibrato delay lines
        private final float[] chorusDelay = new float[2048];
        private int chorusWrite = 0;
        private double lfoPhase = 0.0;

        // Built-in 3-Spring Mechanical Reverb tank (JC-120 & Fender '65 Twin Reverb)
        private static final int[] COMB_LEN = {1387, 1617, 1871, 2113};
        private static final int[] AP_LEN = {241, 557};
        private final float[][] combs = new float[COMB_LEN.length][];
        private final int[] combIdx = new int[COMB_LEN.length];
        private final float[] combLp = new float[COMB_LEN.length];
        private final float[][] allpass = new float[AP_LEN.length][];
        private final int[] apIdx = new int[AP_LEN.length];
        private final BiquadFilter springBand = new BiquadFilter();

        // Rectifier tube sag envelope follower
        private double sagEnv = 0.0;

        // Smoothed parameters
        private double outGain = 0.8, outGainTarget = 0.8;
        private double active = 1.0, activeTarget = 1.0;
        private double reverbMix = 0.0, reverbTarget = 0.0;
        private double modSpeedHz = 1.2, modDepth = 0.0;
        private int jcChorusMode = 1; // 0=VIB, 1=OFF, 2=CHORUS
        private boolean tubeSag = false;
        private boolean spongy = false;

        public PowerAmpStage(AmpSpec spec, String inputJack, AmpState initial) {
            this.spec = spec;
            this.hasVibratoChannel = !spec.id.equals(AmpRegistry.FENDER_TWIN_REVERB_ID) || !"normal".equals(inputJack);
            for (int i = 0; i < COMB_LEN.length; i++) combs[i] = new float[COMB_LEN[i]];
            for (int i = 0; i < AP_LEN.length; i++) allpass[i] = new float[AP_LEN[i]];
            springBand.setPeak(2_100, 1.3, 4.5, RATE_INT);
            configure(initial);
            this.outGain = outGainTarget;
            this.active = activeTarget;
            this.reverbMix = reverbTarget;
        }

        public void configure(AmpState state) {
            activeTarget = spec.isPlayReady(state) ? 1.0 : 0.0;

            double master = 0.75;
            if (spec.id.equals(AmpRegistry.MARSHALL_JCM800_ID)) {
                master = 0.15 + 1.25 * norm(state, "master");
            } else if (spec.id.equals(AmpRegistry.MESA_DUAL_RECTIFIER_ID)) {
                double chMaster = 0.20 + 1.05 * norm(state, "master");
                double globalOut = 0.20 + 1.05 * norm(state, "output");
                double soloBoost = 1.0 + norm(state, "solo") * 0.90; // up to +5.5 dB Solo boost!
                master = chMaster * globalOut * soloBoost;
                tubeSag = value(state, "rectifier") != 0;
                spongy = value(state, "bold_spongy") == 0;
            } else if (spec.id.equals(AmpRegistry.EVH_5150III_ID)) {
                master = 0.15 + 1.25 * norm(state, "volume");
            } else if (spec.id.equals(AmpRegistry.ROLAND_JC_120_ID)) {
                master = 0.25 + 1.05 * norm(state, "volume");
                reverbTarget = norm(state, "reverb") * 0.52;
                modSpeedHz = 0.35 + norm(state, "speed") * 6.5;
                modDepth = norm(state, "depth");
                jcChorusMode = value(state, "chorus_mode");
            } else if (spec.id.equals(AmpRegistry.FENDER_TWIN_REVERB_ID)) {
                master = 0.25 + 1.00 * norm(state, "volume");
                reverbTarget = hasVibratoChannel ? norm(state, "reverb") * 0.60 : 0.0;
                modSpeedHz = 1.2 + norm(state, "speed") * 8.5;
                modDepth = hasVibratoChannel ? norm(state, "intensity") : 0.0;
            }
            outGainTarget = master;

            int pres = valueOr(state, "presence", 50);
            int reso = valueOr(state, "resonance", 50);
            int hash = pres * 101 + reso;
            if (hash != lastPowerEqHash) {
                lastPowerEqHash = hash;
                double pDb = ((pres - 50) / 50.0) * 7.5;
                double rDb = ((reso - 50) / 50.0) * 7.5;
                presenceL.setShelf(4_100, pDb, true, RATE_INT);
                presenceR.setShelf(4_100, pDb, true, RATE_INT);
                resonanceL.setShelf(95, rDb, false, RATE_INT);
                resonanceR.setShelf(95, rDb, false, RATE_INT);
            }
        }

        public void processBlock(float[] left, float[] right, int frames) {
            boolean isJc = spec.id.equals(AmpRegistry.ROLAND_JC_120_ID);
            boolean isTwin = spec.id.equals(AmpRegistry.FENDER_TWIN_REVERB_ID);
            boolean hasSpring = isJc || isTwin;
            double lfoInc = (2.0 * Math.PI * modSpeedHz) / RATE;

            for (int i = 0; i < frames; i++) {
                active += (activeTarget - active) * PARAM_SMOOTH;
                outGain += (outGainTarget - outGain) * PARAM_SMOOTH;
                reverbMix += (reverbTarget - reverbMix) * PARAM_SMOOTH;

                double l = presenceL.next(resonanceL.next(left[i]));
                double r = presenceR.next(resonanceR.next(right[i]));

                // Built-in 3-Spring Reverb (JC-120 & Twin Reverb)
                if (hasSpring && reverbMix > 0.002) {
                    double wet = processSpringReverb(0.5 * (l + r));
                    l += wet * reverbMix;
                    r += wet * reverbMix;
                }

                // Roland JC-120 Dimensional Space Chorus (Dry Left / BBD-Modulated Right!) & True Pitch Vibrato!
                if (isJc && jcChorusMode != 1) {
                    double mono = 0.5 * (l + r);
                    chorusDelay[chorusWrite] = (float) mono;
                    double lfo = Math.sin(lfoPhase);
                    // Classic MN3007 BBD delay sweep (3.5 ms – 11.5 ms)
                    double delaySamples = (jcChorusMode == 2)
                            ? (240.0 + (45.0 + 130.0 * modDepth) * lfo) // Fixed lush CE-1/JC-120 Dimensional Chorus
                            : (180.0 + (20.0 + 165.0 * modDepth) * lfo); // Vibrato pitch sweep
                    double delayed = readChorusInterp(delaySamples);
                    if (++chorusWrite >= chorusDelay.length) chorusWrite = 0;
                    if (jcChorusMode == 2) {
                        // Authentic JC-120 stereo spread: Left speaker = pure dry, Right speaker = pure BBD wet!
                        // (With subtle cross-blend so mono/single-channel listeners still hear lush chorus!)
                        l = mono * 0.82 + delayed * 0.25;
                        r = delayed * 0.82 + mono * 0.25;
                    } else {
                        // VIB mode: 100% pitch-modulated vibrato
                        l = delayed;
                        r = delayed;
                    }
                    lfoPhase += lfoInc;
                    if (lfoPhase >= 2.0 * Math.PI) lfoPhase -= 2.0 * Math.PI;
                }

                // Fender '65 Twin Reverb Optical Tremolo ("Vibrato")
                if (isTwin && modDepth > 0.005) {
                    // Asymmetric opto-coupler bulb response (smooth rounded valleys, crisp peaks)
                    double wave = 0.5 + 0.5 * Math.sin(lfoPhase);
                    double opto = Math.pow(wave, 1.35);
                    double tremGain = 1.0 - modDepth * 0.82 * (1.0 - opto);
                    l *= tremGain;
                    r *= tremGain;
                    lfoPhase += lfoInc;
                    if (lfoPhase >= 2.0 * Math.PI) lfoPhase -= 2.0 * Math.PI;
                }

                // Mesa Dual Rectifier Vacuum Tube Rectifier Sag / Spongy compression
                if (tubeSag || spongy) {
                    double peak = Math.max(Math.abs(l), Math.abs(r));
                    double coeff = peak > sagEnv ? 0.008 : 0.00025;
                    sagEnv += (peak - sagEnv) * coeff;
                    double sagAmt = (tubeSag ? 0.34 : 0.0) + (spongy ? 0.18 : 0.0);
                    double compress = 1.0 / (1.0 + sagEnv * sagAmt * 1.4);
                    l *= compress;
                    r *= compress;
                }

                // Power-tube output saturation + master volume + standby mute
                double g = outGain * active;
                left[i] = (float) Math.tanh(l * g * 0.95);
                right[i] = (float) Math.tanh(r * g * 0.95);
            }
        }

        private double readChorusInterp(double delaySamples) {
            double idx = chorusWrite - delaySamples;
            while (idx < 0) idx += chorusDelay.length;
            int i0 = ((int) idx) % chorusDelay.length;
            int i1 = (i0 + 1) % chorusDelay.length;
            double frac = idx - Math.floor(idx);
            return chorusDelay[i0] + frac * (chorusDelay[i1] - chorusDelay[i0]);
        }

        private double processSpringReverb(double in) {
            double excited = springBand.next(in);
            double sum = 0.0;
            for (int c = 0; c < COMB_LEN.length; c++) {
                float[] buf = combs[c];
                int idx = combIdx[c];
                float y = buf[idx];
                combLp[c] += (y - combLp[c]) * 0.32f; // Metallic spring high-frequency damping
                buf[idx] = (float) (excited + combLp[c] * 0.78f);
                if (++idx >= buf.length) idx = 0;
                combIdx[c] = idx;
                sum += y;
            }
            double y = sum * 0.25;
            for (int a = 0; a < AP_LEN.length; a++) {
                float[] buf = allpass[a];
                int idx = apIdx[a];
                float d = buf[idx];
                double out = -0.58 * y + d;
                buf[idx] = (float) (y + 0.58 * out);
                if (++idx >= buf.length) idx = 0;
                apIdx[a] = idx;
                y = out;
            }
            return y;
        }

        private int value(AmpState state, String name) {
            int idx = spec.controlIndex(name);
            return idx >= 0 ? state.value(idx) : 0;
        }

        private int valueOr(AmpState state, String name, int fallback) {
            int idx = spec.controlIndex(name);
            return idx >= 0 ? state.value(idx) : fallback;
        }

        private double norm(AmpState state, String name) {
            int idx = spec.controlIndex(name);
            return idx >= 0 ? spec.controls.get(idx).normalized(state.value(idx)) : 0.5;
        }
    }

    // ==================== 3. Cabinet IR Stage (Stereo FFT Convolution) ====================

    public static final class CabinetStage {
        private final AmpSpec spec;
        private String activeIrKey = "";
        @Nullable private CabinetIrConvolver convL;
        @Nullable private CabinetIrConvolver convR;
        private boolean bypassed = false;
        private float[] outL = new float[2048];
        private float[] outR = new float[2048];

        public CabinetStage(AmpSpec spec, AmpState initial) {
            this.spec = spec;
            configure(initial);
        }

        public void configure(AmpState state) {
            this.bypassed = state.cabBypass();
            String wantedIr = spec.resolvedIrId(state);
            if (!wantedIr.equals(activeIrKey)) {
                float[] ir = NamAssetLibrary.getIr(wantedIr);
                if (ir != null) {
                    convL = new CabinetIrConvolver(ir);
                    convR = new CabinetIrConvolver(ir);
                    activeIrKey = wantedIr;
                }
            }
        }

        public void processBlock(float[] left, float[] right, int frames) {
            if (bypassed || convL == null || convR == null) return;
            if (outL.length < frames) {
                outL = new float[frames];
                outR = new float[frames];
            }
            convL.process(left, outL, frames);
            convR.process(right, outR, frames);
            for (int i = 0; i < frames; i++) {
                // Slight cabinet makeup gain (cab IRs cut harsh ultrasonic fizz, so +2.5 dB balances perceived loudness)
                left[i] = Math.clamp(outL[i] * 1.32f, -1.0f, 1.0f);
                right[i] = Math.clamp(outR[i] * 1.32f, -1.0f, 1.0f);
            }
        }
    }
}
