package org.haruyq.createmediasystems.audio;

import java.util.Arrays;

import org.haruyq.createmediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.createmediasystems.audio.AcousticProbe.EarlyTap;

/**
 * Pure-Java, zero-allocation 48 kHz studio-grade spatial audio DSP primitives:
 * <ul>
 *   <li>3-band strictly passive damping filter (exact low/mid/high RT60 calibration)</li>
 *   <li>4-stage Schroeder allpass input diffuser (zero metallic transient ringing)</li>
 *   <li>16-channel Modulated Hadamard FDN with dual-bank 250 ms equal-power crossfading</li>
 *   <li>16-tap directional stereo Early Reflections tracking listener head orientation</li>
 *   <li>DC blocker and transparent soft-knee master peak limiter</li>
 * </ul>
 */
public final class AcousticDsp {
    public static final int SAMPLE_RATE = 48_000;
    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float INV_SAMPLE_RATE = 1.0f / SAMPLE_RATE;

    private AcousticDsp() {
    }

    /** Fast, unconditionally stable 1-pole lowpass filter. */
    public static final class OnePoleLowpass {
        private float z;
        private float alpha = 1.0f;

        public void setCutoff(float hz) {
            float clamped = Math.clamp(hz, 40f, SAMPLE_RATE * 0.45f);
            float w = TWO_PI * clamped * INV_SAMPLE_RATE;
            alpha = w / (1.0f + w);
        }

        public float process(float x) {
            z += alpha * (x - z);
            return z;
        }

        public void reset() {
            z = 0f;
        }
    }

    /**
     * Exact complementary 3-band attenuation filter (Low < 350 Hz, Mid 350..2500 Hz, High > 2500 Hz).
     * Because {@code low + mid + high == x} identically and {@code 0 <= gLow, gMid, gHigh <= 0.9995},
     * the transfer function is strictly passive at every frequency (guaranteed FDN stability).
     */
    public static final class ThreeBandDamping {
        private static final float ALPHA_LOW = alphaFor(350.0f);
        private static final float ALPHA_HIGH = alphaFor(2500.0f);
        private float zLow;
        private float zMid;

        private static float alphaFor(float hz) {
            float w = TWO_PI * hz * INV_SAMPLE_RATE;
            return w / (1.0f + w);
        }

        public float process(float x, float gLow, float gMid, float gHigh) {
            zLow += ALPHA_LOW * (x - zLow);
            float aboveLow = x - zLow;
            zMid += ALPHA_HIGH * (aboveLow - zMid);
            float high = aboveLow - zMid;
            return gLow * zLow + gMid * zMid + gHigh * high;
        }

        public void reset() {
            zLow = 0f;
            zMid = 0f;
        }
    }

    /** 4-stage cascaded Schroeder allpass diffuser for lush, ringing-free transient smearing. */
    static final class AllpassDiffuser4 {
        private static final int[] LENGTHS = {142, 211, 379, 521};
        private static final float[] GAINS = {0.58f, 0.56f, 0.54f, 0.52f};
        private final float[][] buffers = new float[4][];
        private final int[] cursors = new int[4];

        AllpassDiffuser4() {
            for (int i = 0; i < 4; i++) {
                buffers[i] = new float[LENGTHS[i]];
            }
        }

        float process(float x) {
            float v = x;
            for (int i = 0; i < 4; i++) {
                float[] buf = buffers[i];
                int c = cursors[i];
                float delayed = buf[c];
                float g = GAINS[i];
                float in = v + delayed * g;
                buf[c] = in;
                v = delayed - in * g;
                if (++c == buf.length) c = 0;
                cursors[i] = c;
            }
            return v;
        }

        void reset() {
            for (int i = 0; i < 4; i++) {
                Arrays.fill(buffers[i], 0f);
                cursors[i] = 0;
            }
        }
    }

    /**
     * Single 16-channel modulated Hadamard FDN bank with 3-band exact RT60 damping.
     */
    static final class FdnBank16 {
        static final int CHANNELS = 16;
        /** Mutually prime base delay lengths (at meanFreePath = 16m, spanning 23..89 ms). */
        private static final int[] BASE_PRIMES = {
                1103, 1277, 1451, 1627, 1811, 2003, 2207, 2417,
                2633, 2851, 3079, 3313, 3557, 3803, 4051, 4297
        };
        /** Staggered LFO rates (Hz) for subtle pitch-safe modulation eliminating metallic modes. */
        private static final float[] LFO_RATES = {
                0.37f, 0.43f, 0.49f, 0.53f, 0.59f, 0.64f, 0.71f, 0.76f,
                0.81f, 0.86f, 0.91f, 0.96f, 1.01f, 1.07f, 0.41f, 0.67f
        };
        /** Orthogonal decorrelated stereo output tap signs (L and R are mutually orthogonal). */
        private static final float[] OUT_L = {
                1, -1, 1, -1, 1, -1, 1, -1, 1, -1, 1, -1, 1, -1, 1, -1
        };
        private static final float[] OUT_R = {
                1, 1, -1, -1, 1, 1, -1, -1, -1, -1, 1, 1, -1, -1, 1, 1
        };
        private static final float MOD_DEPTH_SAMPLES = 11.0f; // +/- 0.23 ms
        private static final int MAX_DELAY = 10_240;          // up to 213 ms per line for huge cathedrals

        private final float[][] lines = new float[CHANNELS][MAX_DELAY];
        private final int[] writeIdx = new int[CHANNELS];
        private final int[] delaySamples = new int[CHANNELS];
        private final float[] gLow = new float[CHANNELS];
        private final float[] gMid = new float[CHANNELS];
        private final float[] gHigh = new float[CHANNELS];
        private final float[] lfoPhase = new float[CHANNELS];
        private final float[] lfoInc = new float[CHANNELS];
        private final ThreeBandDamping[] damping = new ThreeBandDamping[CHANNELS];
        private final float[] readVec = new float[CHANNELS];
        private final float[] mixVec = new float[CHANNELS];
        private float configuredScale = 1.0f;

        FdnBank16() {
            for (int i = 0; i < CHANNELS; i++) {
                damping[i] = new ThreeBandDamping();
                lfoPhase[i] = (i * TWO_PI) / CHANNELS;
                lfoInc[i] = TWO_PI * LFO_RATES[i] * INV_SAMPLE_RATE;
            }
            configureDelays(1.0f);
            updateDecay(1.5f, 1.2f, 0.8f);
        }

        float configuredScale() {
            return configuredScale;
        }

        void configureDelays(float roomScale) {
            configuredScale = Math.clamp(roomScale, 0.30f, 2.25f);
            for (int i = 0; i < CHANNELS; i++) {
                int len = Math.round(BASE_PRIMES[i] * configuredScale);
                delaySamples[i] = Math.clamp(len, 240, MAX_DELAY - 32);
            }
        }

        void updateDecay(float rt60Low, float rt60Mid, float rt60High) {
            float rl = Math.clamp(rt60Low, 0.06f, 10.0f);
            float rm = Math.clamp(rt60Mid, 0.06f, 10.0f);
            float rh = Math.clamp(rt60High, 0.06f, 10.0f);
            for (int i = 0; i < CHANNELS; i++) {
                float dSec = delaySamples[i] * INV_SAMPLE_RATE;
                // Exact RT60 decay per delay pass: 10^(-3 * delaySec / RT60)
                gLow[i] = Math.min(0.9985f, (float) Math.pow(10.0, -3.0 * dSec / rl));
                gMid[i] = Math.min(0.9985f, (float) Math.pow(10.0, -3.0 * dSec / rm));
                gHigh[i] = Math.min(0.9985f, (float) Math.pow(10.0, -3.0 * dSec / rh));
            }
        }

        void processSample(float inL, float inR, float[] outStereo) {
            float sumL = 0f;
            float sumR = 0f;
            for (int i = 0; i < CHANNELS; i++) {
                float phase = lfoPhase[i] + lfoInc[i];
                if (phase >= TWO_PI) phase -= TWO_PI;
                lfoPhase[i] = phase;
                // Fast parabolic sine approximation (accurate to < 0.05 for modulation)
                float mod = fastSin(phase) * MOD_DEPTH_SAMPLES;
                float d = delaySamples[i] + mod;
                int dInt = (int) d;
                float frac = d - dInt;

                float[] buf = lines[i];
                int r0 = writeIdx[i] - dInt;
                if (r0 < 0) r0 += MAX_DELAY;
                int r1 = r0 - 1;
                if (r1 < 0) r1 += MAX_DELAY;

                float delayed = buf[r0] + frac * (buf[r1] - buf[r0]);
                float damped = damping[i].process(delayed, gLow[i], gMid[i], gHigh[i]);
                readVec[i] = damped;
                sumL += damped * OUT_L[i];
                sumR += damped * OUT_R[i];
            }

            // Unitary 16x16 Fast Walsh-Hadamard Transform (energy-preserving: scale = 1/sqrt(16) = 0.25)
            fwht16(readVec, mixVec);

            float injectL = inL * 0.25f;
            float injectR = inR * 0.25f;
            for (int i = 0; i < CHANNELS; i++) {
                float inj = ((i & 1) == 0 ? injectL : injectR) * ((i & 2) == 0 ? 1f : -1f);
                int w = writeIdx[i];
                lines[i][w] = mixVec[i] * 0.25f + inj;
                if (++w == MAX_DELAY) w = 0;
                writeIdx[i] = w;
            }

            // 1 / sqrt(16) = 0.25 normalization gives unity-RMS diffuse tail
            outStereo[0] = sumL * 0.25f;
            outStereo[1] = sumR * 0.25f;
        }

        void reset() {
            for (int i = 0; i < CHANNELS; i++) {
                Arrays.fill(lines[i], 0f);
                writeIdx[i] = 0;
                damping[i].reset();
            }
        }

        /** In-place-style 16-point Fast Walsh-Hadamard Transform (64 add/subs, zero multiplies). */
        static void fwht16(float[] in, float[] out) {
            // Stage 1 (stride 1)
            for (int i = 0; i < 16; i += 2) {
                float a = in[i], b = in[i + 1];
                out[i] = a + b;
                out[i + 1] = a - b;
            }
            // Stage 2 (stride 2)
            for (int i = 0; i < 16; i += 4) {
                for (int j = 0; j < 2; j++) {
                    float a = out[i + j], b = out[i + j + 2];
                    out[i + j] = a + b;
                    out[i + j + 2] = a - b;
                }
            }
            // Stage 3 (stride 4)
            for (int i = 0; i < 16; i += 8) {
                for (int j = 0; j < 4; j++) {
                    float a = out[i + j], b = out[i + j + 4];
                    out[i + j] = a + b;
                    out[i + j + 4] = a - b;
                }
            }
            // Stage 4 (stride 8)
            for (int j = 0; j < 8; j++) {
                float a = out[j], b = out[j + 8];
                out[j] = a + b;
                out[j + 8] = a - b;
            }
        }

        private static float fastSin(float rad) {
            float x = rad - (float) Math.PI;
            float y = -x * (float) (4.0 / Math.PI) * (1.0f - Math.abs(x) * (float) (1.0 / Math.PI));
            return 0.225f * (y * Math.abs(y) - y) + y;
        }
    }

    /**
     * Dual-bank crossfading 16-channel Modulated Hadamard FDN late reverberator with input pre-delay
     * and 4-stage allpass diffusion. Smoothly transitions across arbitrary room sizes with zero clicks or pitch warble.
     */
    public static final class FdnReverb16 {
        private static final int PRE_DELAY_MAX = 12_000; // 250 ms
        private static final int XFADE_SAMPLES = SAMPLE_RATE / 4; // 250 ms crossfade
        private final float[] preDelayL = new float[PRE_DELAY_MAX];
        private final float[] preDelayR = new float[PRE_DELAY_MAX];
        private int preWrite;
        private float currentPreDelay = 480f;
        private float targetPreDelay = 480f;

        private final AllpassDiffuser4 diffL = new AllpassDiffuser4();
        private final AllpassDiffuser4 diffR = new AllpassDiffuser4();
        private final FdnBank16 bankA = new FdnBank16();
        private final FdnBank16 bankB = new FdnBank16();
        private boolean usingB;
        private int xfadePos = XFADE_SAMPLES;

        private float rtLow = 1.2f, rtMid = 1.0f, rtHigh = 0.7f;
        private float targetRtLow = 1.2f, targetRtMid = 1.0f, targetRtHigh = 0.7f;
        private float lateLevel = 0.35f, targetLateLevel = 0.35f;
        private final float[] tmpA = new float[2];
        private final float[] tmpB = new float[2];

        public void setProfile(RoomProfile profile, float wetScale) {
            targetRtLow = profile.rt60Low();
            targetRtMid = profile.rt60Mid();
            targetRtHigh = profile.rt60High();
            targetPreDelay = Math.clamp(profile.preDelayMs() * 0.001f * SAMPLE_RATE, 48f, PRE_DELAY_MAX - 16f);
            targetLateLevel = Math.clamp(profile.lateLevel() * wetScale, 0f, 1.8f);

            float desiredScale = Math.clamp(profile.meanFreePath() / 16.0f, 0.32f, 2.20f);
            FdnBank16 active = usingB ? bankB : bankA;
            if (xfadePos >= XFADE_SAMPLES && Math.abs(desiredScale - active.configuredScale()) / active.configuredScale() > 0.18f) {
                FdnBank16 next = usingB ? bankA : bankB;
                next.reset();
                next.configureDelays(desiredScale);
                next.updateDecay(targetRtLow, targetRtMid, targetRtHigh);
                usingB = !usingB;
                xfadePos = 0;
            }
        }

        /** Renders late reverberation for {@code frames} samples and adds it into {@code outL, outR}. */
        public void processBlock(float[] inL, float[] inR, float[] outL, float[] outR, int frames) {
            // Smooth RT60 coefficients once per block (zero pitch artifacts, negligible cost)
            float rtSmooth = 0.12f;
            rtLow += (targetRtLow - rtLow) * rtSmooth;
            rtMid += (targetRtMid - rtMid) * rtSmooth;
            rtHigh += (targetRtHigh - rtHigh) * rtSmooth;
            bankA.updateDecay(rtLow, rtMid, rtHigh);
            if (xfadePos < XFADE_SAMPLES || usingB) {
                bankB.updateDecay(rtLow, rtMid, rtHigh);
            }

            float levelStep = (targetLateLevel - lateLevel) / Math.max(1, frames);
            float pdSmooth = 0.0008f;

            for (int i = 0; i < frames; i++) {
                lateLevel += levelStep;
                currentPreDelay += (targetPreDelay - currentPreDelay) * pdSmooth;

                preDelayL[preWrite] = inL[i];
                preDelayR[preWrite] = inR[i];
                int dInt = (int) currentPreDelay;
                float dFrac = currentPreDelay - dInt;
                int rIdx0 = preWrite - dInt;
                if (rIdx0 < 0) rIdx0 += PRE_DELAY_MAX;
                int rIdx1 = rIdx0 - 1;
                if (rIdx1 < 0) rIdx1 += PRE_DELAY_MAX;
                float pL = preDelayL[rIdx0] + dFrac * (preDelayL[rIdx1] - preDelayL[rIdx0]);
                float pR = preDelayR[rIdx0] + dFrac * (preDelayR[rIdx1] - preDelayR[rIdx0]);
                if (++preWrite == PRE_DELAY_MAX) preWrite = 0;

                float dL = diffL.process(pL);
                float dR = diffR.process(pR);

                float wetL, wetR;
                if (xfadePos < XFADE_SAMPLES) {
                    float t = (float) xfadePos / XFADE_SAMPLES;
                    float fadeIn = (float) Math.sin(t * (Math.PI * 0.5));
                    float fadeOut = (float) Math.cos(t * (Math.PI * 0.5));
                    bankA.processSample(dL, dR, tmpA);
                    bankB.processSample(dL, dR, tmpB);
                    if (usingB) {
                        wetL = tmpA[0] * fadeOut + tmpB[0] * fadeIn;
                        wetR = tmpA[1] * fadeOut + tmpB[1] * fadeIn;
                    } else {
                        wetL = tmpB[0] * fadeOut + tmpA[0] * fadeIn;
                        wetR = tmpB[1] * fadeOut + tmpA[1] * fadeIn;
                    }
                    xfadePos++;
                } else {
                    FdnBank16 active = usingB ? bankB : bankA;
                    active.processSample(dL, dR, tmpA);
                    wetL = tmpA[0];
                    wetR = tmpA[1];
                }

                outL[i] += wetL * lateLevel;
                outR[i] += wetR * lateLevel;
            }
        }

        public void reset() {
            Arrays.fill(preDelayL, 0f);
            Arrays.fill(preDelayR, 0f);
            preWrite = 0;
            diffL.reset();
            diffR.reset();
            bankA.reset();
            bankB.reset();
            xfadePos = XFADE_SAMPLES;
        }
    }

    /**
     * 16-tap directional stereo Early Reflections processor. Each reflection tap retains its 3D arrival
     * direction so turning the player's head naturally rotates early wall echoes in stereo.
     */
    public static final class EarlyReflections16 {
        private static final int RING_SIZE = 16_384; // 341 ms
        private static final int RING_MASK = RING_SIZE - 1;
        private static final int XFADE_SAMPLES = SAMPLE_RATE / 10; // 100 ms tap-set crossfade

        private final float[] ring = new float[RING_SIZE];
        private final float[] ringLp = new float[RING_SIZE];
        private final OnePoleLowpass lpFilter = new OnePoleLowpass();
        private int writeIdx;

        private EarlyTap[] currentTaps = new EarlyTap[0];
        private EarlyTap[] previousTaps = new EarlyTap[0];
        private int xfadePos = XFADE_SAMPLES;
        private float level = 0.25f;
        private float targetLevel = 0.25f;

        public EarlyReflections16() {
            lpFilter.setCutoff(1600.0f);
        }

        public void setTaps(EarlyTap[] taps, float earlyLevel) {
            previousTaps = currentTaps;
            currentTaps = taps != null ? taps : new EarlyTap[0];
            xfadePos = 0;
            targetLevel = Math.clamp(earlyLevel, 0f, 1.5f);
        }

        public void processBlock(float[] inMono, float[] outL, float[] outR, int frames,
                                 float rightX, float rightY, float rightZ) {
            float levelStep = (targetLevel - level) / Math.max(1, frames);
            EarlyTap[] curr = currentTaps;
            EarlyTap[] prev = previousTaps;

            for (int i = 0; i < frames; i++) {
                level += levelStep;
                float x = inMono[i];
                ring[writeIdx] = x;
                ringLp[writeIdx] = lpFilter.process(x);

                float eL = 0f;
                float eR = 0f;
                if (xfadePos < XFADE_SAMPLES) {
                    float t = (float) xfadePos / XFADE_SAMPLES;
                    float wIn = t;
                    float wOut = 1.0f - t;
                    for (EarlyTap tap : curr) {
                        int d = Math.clamp(Math.round(tap.delaySeconds() * SAMPLE_RATE), 8, RING_SIZE - 40);
                        float pan = Math.clamp(tap.dirX() * rightX + tap.dirY() * rightY + tap.dirZ() * rightZ, -1f, 1f);
                        int itd = Math.round(pan * 18f);
                        int idxL = (writeIdx - d + Math.max(0, itd)) & RING_MASK;
                        int idxR = (writeIdx - d + Math.max(0, -itd)) & RING_MASK;
                        float highRatio = tap.gainHigh() / Math.max(0.01f, tap.gainMid());
                        float sL = ringLp[idxL] * (1f - highRatio * 0.55f) + ring[idxL] * (highRatio * 0.55f);
                        float sR = ringLp[idxR] * (1f - highRatio * 0.55f) + ring[idxR] * (highRatio * 0.55f);
                        float gL = tap.gainMid() * (0.72f - 0.28f * pan) * wIn;
                        float gR = tap.gainMid() * (0.72f + 0.28f * pan) * wIn;
                        eL += sL * gL;
                        eR += sR * gR;
                    }
                    for (EarlyTap tap : prev) {
                        int d = Math.clamp(Math.round(tap.delaySeconds() * SAMPLE_RATE), 8, RING_SIZE - 40);
                        float pan = Math.clamp(tap.dirX() * rightX + tap.dirY() * rightY + tap.dirZ() * rightZ, -1f, 1f);
                        int idx = (writeIdx - d) & RING_MASK;
                        float s = ringLp[idx] * 0.5f + ring[idx] * 0.5f;
                        eL += s * tap.gainMid() * (0.72f - 0.28f * pan) * wOut;
                        eR += s * tap.gainMid() * (0.72f + 0.28f * pan) * wOut;
                    }
                    xfadePos++;
                } else {
                    for (EarlyTap tap : curr) {
                        int d = Math.clamp(Math.round(tap.delaySeconds() * SAMPLE_RATE), 8, RING_SIZE - 40);
                        float pan = Math.clamp(tap.dirX() * rightX + tap.dirY() * rightY + tap.dirZ() * rightZ, -1f, 1f);
                        int itd = Math.round(pan * 18f);
                        int idxL = (writeIdx - d + Math.max(0, itd)) & RING_MASK;
                        int idxR = (writeIdx - d + Math.max(0, -itd)) & RING_MASK;
                        float highRatio = Math.clamp(tap.gainHigh() / Math.max(0.01f, tap.gainMid()), 0f, 1.2f);
                        float bright = Math.min(1f, highRatio * 0.55f);
                        float sL = ringLp[idxL] * (1f - bright) + ring[idxL] * bright;
                        float sR = ringLp[idxR] * (1f - bright) + ring[idxR] * bright;
                        eL += sL * tap.gainMid() * (0.72f - 0.28f * pan);
                        eR += sR * tap.gainMid() * (0.72f + 0.28f * pan);
                    }
                }

                outL[i] += eL * level;
                outR[i] += eR * level;
                writeIdx = (writeIdx + 1) & RING_MASK;
            }
        }

        public void reset() {
            Arrays.fill(ring, 0f);
            Arrays.fill(ringLp, 0f);
            lpFilter.reset();
            writeIdx = 0;
            xfadePos = XFADE_SAMPLES;
        }
    }

    /** DC blocker (15 Hz highpass) + transparent soft-knee peak limiter with NaN/Inf protection. */
    public static final class MasterLimiter {
        private static final float DC_R = 0.998f;
        private static final float THRESHOLD = 0.85f;
        private static final float CEILING = 0.98f;
        private static final float RELEASE_COEFF = (float) Math.exp(-1.0 / (0.080 * SAMPLE_RATE));

        private float dcInL, dcOutL;
        private float dcInR, dcOutR;
        private float env = 1.0f;

        public void processBlock(float[] left, float[] right, int frames) {
            for (int i = 0; i < frames; i++) {
                float xL = left[i];
                float xR = right[i];
                if (!Float.isFinite(xL)) xL = 0f;
                if (!Float.isFinite(xR)) xR = 0f;

                float yL = xL - dcInL + DC_R * dcOutL;
                dcInL = xL;
                dcOutL = yL;

                float yR = xR - dcInR + DC_R * dcOutR;
                dcInR = xR;
                dcOutR = yR;

                float peak = Math.max(Math.abs(yL), Math.abs(yR));
                float desiredGain = peak > THRESHOLD ? (THRESHOLD + (peak - THRESHOLD) * 0.25f) / peak : 1.0f;
                if (desiredGain < env) {
                    env = desiredGain; // instant attack prevents clipping spikes
                } else {
                    env = desiredGain + (env - desiredGain) * RELEASE_COEFF;
                }

                yL *= env;
                yR *= env;
                left[i] = softClip(yL);
                right[i] = softClip(yR);
            }
        }

        private static float softClip(float x) {
            if (x > CEILING) return CEILING;
            if (x < -CEILING) return -CEILING;
            return x;
        }

        public void reset() {
            dcInL = dcOutL = dcInR = dcOutR = 0f;
            env = 1.0f;
        }
    }
}
