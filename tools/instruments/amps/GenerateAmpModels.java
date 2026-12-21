import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/**
 * Reproducible, self-contained generator for:
 * 1) 9 original, genuine Neural Amp Modeler (.nam v0.5.4 WaveNet) captures trained via analytical
 *    backpropagation + Adam on physically modeled guitar amplifier circuits at 48 kHz.
 * 2) 5 physically modeled minimum-phase + cabinet-reflection 48 kHz 24-bit .wav Cabinet IRs.
 *
 * Run from repo root:
 *   javac tools/instruments/amps/GenerateAmpModels.java
 *   java -cp tools/instruments/amps GenerateAmpModels
 */
public final class GenerateAmpModels {
    private static final int SAMPLE_RATE = 48_000;
    private static final Path NAM_OUT = Path.of("src/main/resources/assets/create_media_systems/nam");
    private static final Path IR_OUT = Path.of("src/main/resources/assets/create_media_systems/ir");

    // WaveNet architecture: 1 LayerArray (channels=10, kernel=3, dilations=[1, 2, 4, 8, 16, 32, 64], Tanh, head_bias=false)
    // Receptive field = 1 + 2*(1+2+4+8+16+32+64) = 255 samples (5.3 ms) -> captures full low-end guitar tightness & saturation!
    private static final int CH = 10;
    private static final int KERNEL = 3;
    private static final int[] DILATIONS = {1, 2, 4, 8, 16, 32, 64};
    private static final float HEAD_SCALE = 0.05f;

    public static void main(String[] args) throws IOException {
        Files.createDirectories(NAM_OUT);
        Files.createDirectories(IR_OUT);

        System.out.println("=== Generating 48 kHz Minimum-Phase Cabinet IRs ===");
        generateCabinetIr("jc120_2x12.wav", new CabSpec(
                82, 2.2, 68, 220, -1.5, 1400, 1.5, 4200, 3.0, 6800, 2.2, 0.08, 11));
        generateCabinetIr("twin_2x12_jensen.wav", new CabSpec(
                95, 2.8, 72, 380, -3.5, 2200, 2.5, 4600, 4.5, 5800, 2.8, 0.10, 23));
        generateCabinetIr("marshall_1960a_4x12.wav", new CabSpec(
                102, 5.2, 78, 420, -4.2, 1850, 3.6, 3900, 4.8, 5200, 3.6, 0.13, 37));
        generateCabinetIr("mesa_recto_4x12_v30.wav", new CabSpec(
                92, 6.0, 74, 340, -3.0, 2550, 5.8, 3600, 2.4, 5000, 4.0, 0.14, 51));
        generateCabinetIr("evh_5150_4x12_g12evh.wav", new CabSpec(
                98, 4.8, 76, 360, -2.5, 1950, 4.6, 3400, 3.5, 5100, 3.8, 0.12, 67));

        System.out.println("=== Training 9 Built-in WaveNet .nam Amp Captures ===");
        float[] trainX = buildTrainingExcitation(3200, 1337L);
        float[] evalX = buildTrainingExcitation(1600, 9999L);

        // Pre-highpass, pre-mid-boost freq/dB, stages (drive, asymBias, postLpHz), post-eq (lowHz/dB, midHz/dB, hiHz/dB), outGain
        trainAndSave("jc_120_clean.nam", "Roland JC-120 Clean",
                simulateCircuit(trainX, 68, 3200, 2.2, new Stage[]{
                        new Stage(1.05, 0.00, 9500)
                }, 110, 0.5, 700, -0.5, 4200, 2.2, 0.92),
                simulateCircuit(evalX, 68, 3200, 2.2, new Stage[]{
                        new Stage(1.05, 0.00, 9500)
                }, 110, 0.5, 700, -0.5, 4200, 2.2, 0.92),
                trainX, evalX, 101L);

        trainAndSave("twin_reverb_clean.nam", "Fender '65 Twin Reverb",
                simulateCircuit(trainX, 78, 4400, 3.4, new Stage[]{
                        new Stage(1.45, 0.06, 7800),
                        new Stage(1.18, -0.04, 7200)
                }, 105, 1.8, 420, -4.5, 4500, 4.0, 0.88),
                simulateCircuit(evalX, 78, 4400, 3.4, new Stage[]{
                        new Stage(1.45, 0.06, 7800),
                        new Stage(1.18, -0.04, 7200)
                }, 105, 1.8, 420, -4.5, 4500, 4.0, 0.88),
                trainX, evalX, 202L);

        trainAndSave("jcm800_2203.nam", "Marshall JCM800 2203",
                simulateCircuit(trainX, 145, 1550, 5.2, new Stage[]{
                        new Stage(2.8, 0.14, 5200),
                        new Stage(3.2, -0.22, 4600),
                        new Stage(2.1, 0.08, 4800)
                }, 130, 1.0, 1700, 4.2, 3400, 2.5, 0.78),
                simulateCircuit(evalX, 145, 1550, 5.2, new Stage[]{
                        new Stage(2.8, 0.14, 5200),
                        new Stage(3.2, -0.22, 4600),
                        new Stage(2.1, 0.08, 4800)
                }, 130, 1.0, 1700, 4.2, 3400, 2.5, 0.78),
                trainX, evalX, 303L);

        trainAndSave("dual_rectifier_clean.nam", "Mesa Dual Rectifier Ch1 Clean",
                simulateCircuit(trainX, 72, 2600, 1.5, new Stage[]{
                        new Stage(1.30, 0.03, 8200),
                        new Stage(1.10, -0.02, 7600)
                }, 100, 2.4, 550, -1.8, 3800, 2.2, 0.90),
                simulateCircuit(evalX, 72, 2600, 1.5, new Stage[]{
                        new Stage(1.30, 0.03, 8200),
                        new Stage(1.10, -0.02, 7600)
                }, 100, 2.4, 550, -1.8, 3800, 2.2, 0.90),
                trainX, evalX, 404L);

        trainAndSave("dual_rectifier_vintage.nam", "Mesa Dual Rectifier Ch2 Vintage",
                simulateCircuit(trainX, 115, 1150, 4.0, new Stage[]{
                        new Stage(3.6, 0.12, 4800),
                        new Stage(3.4, -0.16, 4200),
                        new Stage(2.6, 0.10, 4100)
                }, 120, 3.0, 950, 2.6, 3000, 1.0, 0.76),
                simulateCircuit(evalX, 115, 1150, 4.0, new Stage[]{
                        new Stage(3.6, 0.12, 4800),
                        new Stage(3.4, -0.16, 4200),
                        new Stage(2.6, 0.10, 4100)
                }, 120, 3.0, 950, 2.6, 3000, 1.0, 0.76),
                trainX, evalX, 505L);

        trainAndSave("dual_rectifier_modern.nam", "Mesa Dual Rectifier Ch3 Modern",
                simulateCircuit(trainX, 155, 1800, 5.8, new Stage[]{
                        new Stage(4.8, 0.18, 5600),
                        new Stage(4.5, -0.24, 4900),
                        new Stage(3.8, 0.15, 4500),
                        new Stage(2.6, -0.10, 4400)
                }, 105, 4.5, 580, -3.5, 3900, 3.8, 0.74),
                simulateCircuit(evalX, 155, 1800, 5.8, new Stage[]{
                        new Stage(4.8, 0.18, 5600),
                        new Stage(4.5, -0.24, 4900),
                        new Stage(3.8, 0.15, 4500),
                        new Stage(2.6, -0.10, 4400)
                }, 105, 4.5, 580, -3.5, 3900, 3.8, 0.74),
                trainX, evalX, 606L);

        trainAndSave("evh_5150_green.nam", "EVH 5150III Ch1 Green",
                simulateCircuit(trainX, 82, 3400, 2.4, new Stage[]{
                        new Stage(1.38, 0.04, 8400),
                        new Stage(1.12, -0.02, 7800)
                }, 115, 1.2, 650, -1.2, 4000, 2.8, 0.90),
                simulateCircuit(evalX, 82, 3400, 2.4, new Stage[]{
                        new Stage(1.38, 0.04, 8400),
                        new Stage(1.12, -0.02, 7800)
                }, 115, 1.2, 650, -1.2, 4000, 2.8, 0.90),
                trainX, evalX, 707L);

        trainAndSave("evh_5150_blue.nam", "EVH 5150III Ch2 Blue",
                simulateCircuit(trainX, 160, 1750, 5.6, new Stage[]{
                        new Stage(3.8, 0.15, 5400),
                        new Stage(3.9, -0.19, 4800),
                        new Stage(2.7, 0.12, 4700)
                }, 118, 2.2, 1400, 3.4, 3600, 2.6, 0.76),
                simulateCircuit(evalX, 160, 1750, 5.6, new Stage[]{
                        new Stage(3.8, 0.15, 5400),
                        new Stage(3.9, -0.19, 4800),
                        new Stage(2.7, 0.12, 4700)
                }, 118, 2.2, 1400, 3.4, 3600, 2.6, 0.76),
                trainX, evalX, 808L);

        trainAndSave("evh_5150_red.nam", "EVH 5150III Ch3 Red",
                simulateCircuit(trainX, 185, 2050, 6.4, new Stage[]{
                        new Stage(5.2, 0.16, 5800),
                        new Stage(5.0, -0.22, 5100),
                        new Stage(4.2, 0.14, 4800),
                        new Stage(3.0, -0.12, 4600)
                }, 110, 3.2, 1250, 2.8, 4100, 3.6, 0.74),
                simulateCircuit(evalX, 185, 2050, 6.4, new Stage[]{
                        new Stage(5.2, 0.16, 5800),
                        new Stage(5.0, -0.22, 5100),
                        new Stage(4.2, 0.14, 4800),
                        new Stage(3.0, -0.12, 4600)
                }, 110, 3.2, 1250, 2.8, 4100, 3.6, 0.74),
                trainX, evalX, 909L);

        System.out.println("=== Done! All 9 .nam models and 5 .wav IRs written cleanly ===");
    }

    // ==================== 1. Physical Guitar Amp Circuit Simulator ====================

    private record Stage(double drive, double asymBias, double postLpHz) {}

    private static float[] buildTrainingExcitation(int length, long seed) {
        Random rng = new Random(seed);
        float[] x = new float[length];
        // Realistic guitar spectrum: fundamental + harmonic plucks across 82 Hz – 2600 Hz + dynamic swells + transients
        double[] freqs = {82.4, 110.0, 146.8, 196.0, 246.9, 329.6, 440.0, 659.3, 987.8, 1480.0, 2217.0};
        for (int i = 0; i < length; i++) {
            double t = i / (double) SAMPLE_RATE;
            // Amplitude envelope covering soft clean picking (0.04) up to hard power-chord attack (0.85)
            double env = 0.08 + 0.78 * Math.pow(0.5 + 0.5 * Math.sin(2.0 * Math.PI * 3.7 * t + 0.4), 1.4);
            double sig = 0.0;
            for (int f = 0; f < freqs.length; f++) {
                double w = (f < 5 ? 0.24 : 0.11) / (1.0 + 0.18 * f);
                double phase = 2.0 * Math.PI * freqs[f] * t * (1.0 + 0.008 * Math.sin(2.0 * Math.PI * 5.0 * t)) + f * 1.13;
                sig += w * Math.sin(phase);
            }
            // Add realistic pick transient broadband bursts
            double noise = (rng.nextDouble() * 2.0 - 1.0) * 0.12;
            x[i] = (float) Math.max(-0.95, Math.min(0.95, (sig + noise) * env));
        }
        return x;
    }

    private static float[] simulateCircuit(float[] input, double preHpHz, double prePeakHz, double prePeakDb,
                                           Stage[] stages, double lowHz, double lowDb,
                                           double midHz, double midDb, double hiHz, double hiDb, double outGain) {
        Biquad preHp = Biquad.highPass(preHpHz, 0.707);
        Biquad prePeak = Biquad.peak(prePeakHz, 1.1, prePeakDb);
        Biquad[] stageLps = new Biquad[stages.length];
        Biquad[] stageHps = new Biquad[stages.length];
        for (int s = 0; s < stages.length; s++) {
            stageLps[s] = Biquad.lowPass(stages[s].postLpHz, 0.72);
            stageHps[s] = Biquad.highPass(35.0, 0.707);
        }
        Biquad postLow = Biquad.lowShelf(lowHz, 0.75, lowDb);
        Biquad postMid = Biquad.peak(midHz, 1.0, midDb);
        Biquad postHi = Biquad.highShelf(hiHz, 0.75, hiDb);
        Biquad dcBlock = Biquad.highPass(22.0, 0.707);

        float[] out = new float[input.length];
        for (int i = 0; i < input.length; i++) {
            double y = prePeak.next(preHp.next(input[i]));
            for (int s = 0; s < stages.length; s++) {
                Stage st = stages[s];
                double driven = y * st.drive + st.asymBias;
                // Smooth asymmetric 12AX7 triode transfer curve (subtract DC offset of bias)
                double clipped = Math.tanh(driven) - Math.tanh(st.asymBias);
                // Subtle odd/even tube knee
                clipped = clipped + 0.08 * clipped * clipped * Math.signum(st.asymBias + 0.001);
                y = stageLps[s].next(stageHps[s].next(clipped));
            }
            y = postHi.next(postMid.next(postLow.next(y)));
            y = dcBlock.next(y) * outGain;
            out[i] = (float) Math.max(-0.98, Math.min(0.98, y));
        }
        return out;
    }

    // ==================== 2. Analytical WaveNet Backprop + Adam Trainer ====================

    private static void trainAndSave(String fileName, String label,
                                     float[] targetTrain, float[] targetEval,
                                     float[] trainX, float[] evalX, long seed) throws IOException {
        TrainableWaveNet net = new TrainableWaveNet(seed);
        int steps = 560;
        float lr = 0.016f;
        float bestEsr = Float.MAX_VALUE;
        float[] bestWeights = null;

        for (int step = 0; step < steps; step++) {
            float curLr = step > 420 ? lr * 0.15f : (step > 260 ? lr * 0.45f : lr);
            net.trainStep(trainX, targetTrain, curLr);
            if ((step + 1) % 35 == 0 || step == steps - 1) {
                float esr = net.evalEsr(evalX, targetEval);
                if (esr < bestEsr) {
                    bestEsr = esr;
                    bestWeights = net.exportWeights();
                }
            }
        }
        float[] finalWeights = bestWeights != null ? bestWeights : net.exportWeights();
        double rms = 0;
        for (float v : targetEval) rms += v * v;
        double loudnessDb = 10.0 * Math.log10(Math.max(1e-9, rms / targetEval.length));
        String json = buildNamJson(label, finalWeights, loudnessDb);
        Files.writeString(NAM_OUT.resolve(fileName), json, StandardCharsets.UTF_8);
        System.out.printf(Locale.ROOT, "  %-30s  ESR = %.5f  weights = %d  loudness = %.2f dB%n",
                fileName, bestEsr, finalWeights.length, loudnessDb);
    }

    /**
     * Exact differentiable mirror of a single-LayerArray NAM WaveNet (CH=8, K=3, dilations=[1,2,4,8,16], Tanh).
     * Exports weights in the exact flattened order expected by NeuralAmpModelerCore & NamWaveNet.
     */
    private static final class TrainableWaveNet {
        final int L = DILATIONS.length;
        // Parameters:
        // rechannel: [CH] (1 -> CH, no bias)
        // per layer l:
        //   convW[l][o][i][k] (CH x CH x 3)
        //   convB[l][o] (CH)
        //   mixinW[l][o] (CH, 1 -> CH, no bias)
        //   l1x1W[l][o][i] (CH x CH)
        //   l1x1B[l][o] (CH)
        // headRechannelW[i] (1 x CH, kernel=1, no bias)
        // headScale = HEAD_SCALE
        final float[] rechW = new float[CH];
        final float[][][][] convW = new float[L][CH][CH][KERNEL];
        final float[][] convB = new float[L][CH];
        final float[][] mixinW = new float[L][CH];
        final float[][][] l1x1W = new float[L][CH][CH];
        final float[][] l1x1B = new float[L][CH];
        final float[] headW = new float[CH];

        // Flattened Adam state matching export order (excluding fixed headScale)
        final int numParams;
        final float[] grad;
        final float[] m;
        final float[] v;
        int adamT = 0;

        TrainableWaveNet(long seed) {
            Random rng = new Random(seed);
            float scaleRech = 0.6f;
            for (int c = 0; c < CH; c++) rechW[c] = (float) (rng.nextGaussian() * scaleRech);
            for (int l = 0; l < L; l++) {
                float scConv = (float) (0.28 / Math.sqrt(CH * KERNEL));
                float sc1x1 = (float) (0.28 / Math.sqrt(CH));
                for (int o = 0; o < CH; o++) {
                    mixinW[l][o] = (float) (rng.nextGaussian() * 0.45);
                    convB[l][o] = (float) (rng.nextGaussian() * 0.02);
                    l1x1B[l][o] = 0f;
                    for (int i = 0; i < CH; i++) {
                        l1x1W[l][o][i] = (float) (rng.nextGaussian() * sc1x1);
                        for (int k = 0; k < KERNEL; k++) {
                            convW[l][o][i][k] = (float) (rng.nextGaussian() * scConv);
                        }
                    }
                }
            }
            for (int i = 0; i < CH; i++) headW[i] = (float) (rng.nextGaussian() * (1.2 / Math.sqrt(CH)));

            this.numParams = CH + L * (CH * CH * KERNEL + CH + CH + CH * CH + CH) + CH;
            this.grad = new float[numParams];
            this.m = new float[numParams];
            this.v = new float[numParams];
        }

        float[] exportWeights() {
            float[] out = new float[numParams + 1];
            int p = 0;
            // 1. rechannel (CH x 1)
            for (int o = 0; o < CH; o++) out[p++] = rechW[o];
            // 2. layers
            for (int l = 0; l < L; l++) {
                // conv: for o, for i, for k
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++)
                        for (int k = 0; k < KERNEL; k++) out[p++] = convW[l][o][i][k];
                // conv bias
                for (int o = 0; o < CH; o++) out[p++] = convB[l][o];
                // input_mixin (CH x 1, no bias)
                for (int o = 0; o < CH; o++) out[p++] = mixinW[l][o];
                // layer1x1 weight (CH x CH)
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++) out[p++] = l1x1W[l][o][i];
                // layer1x1 bias
                for (int o = 0; o < CH; o++) out[p++] = l1x1B[l][o];
            }
            // 3. head_rechannel (1 x CH, kernel=1, no bias)
            for (int i = 0; i < CH; i++) out[p++] = headW[i];
            // 4. head_scale
            out[p++] = HEAD_SCALE;
            return out;
        }

        void trainStep(float[] x, float[] target, float lr) {
            int T = x.length;
            int rfSkip = 280; // Ignore initial receptive-field transient in loss
            float[][][] layerIn = new float[L + 1][CH][T];
            float[][][] zAct = new float[L][CH][T];
            float[] yPred = new float[T];

            // Forward: rechannel
            for (int c = 0; c < CH; c++) {
                float w = rechW[c];
                float[] dst = layerIn[0][c];
                for (int t = 0; t < T; t++) dst[t] = w * x[t];
            }

            float[][] headSum = new float[CH][T];
            for (int l = 0; l < L; l++) {
                int dil = DILATIONS[l];
                float[][] in = layerIn[l];
                float[][] next = layerIn[l + 1];
                float[][] act = zAct[l];

                for (int o = 0; o < CH; o++) {
                    float b = convB[l][o];
                    float mw = mixinW[l][o];
                    float[] ao = act[o];
                    for (int t = 0; t < T; t++) ao[t] = b + mw * x[t];
                    for (int i = 0; i < CH; i++) {
                        float[] ini = in[i];
                        float w0 = convW[l][o][i][0]; // lookback 2*dil
                        float w1 = convW[l][o][i][1]; // lookback 1*dil
                        float w2 = convW[l][o][i][2]; // lookback 0
                        int lb0 = 2 * dil;
                        int lb1 = dil;
                        for (int t = 0; t < T; t++) {
                            float s = w2 * ini[t];
                            if (t >= lb1) s += w1 * ini[t - lb1];
                            if (t >= lb0) s += w0 * ini[t - lb0];
                            ao[t] += s;
                        }
                    }
                    float[] ho = headSum[o];
                    for (int t = 0; t < T; t++) {
                        float a = (float) Math.tanh(ao[t]);
                        ao[t] = a;
                        ho[t] += a;
                    }
                }
                // layer1x1 + residual
                for (int o = 0; o < CH; o++) {
                    float b = l1x1B[l][o];
                    float[] no = next[o];
                    float[] ino = in[o];
                    for (int t = 0; t < T; t++) no[t] = ino[t] + b;
                    for (int i = 0; i < CH; i++) {
                        float w = l1x1W[l][o][i];
                        float[] ai = act[i];
                        for (int t = 0; t < T; t++) no[t] += w * ai[t];
                    }
                }
            }

            // Head projection + head_scale
            for (int c = 0; c < CH; c++) {
                float w = headW[c] * HEAD_SCALE;
                float[] hc = headSum[c];
                for (int t = 0; t < T; t++) yPred[t] += w * hc[t];
            }

            // Loss gradient: ESR + pre-emphasized high-frequency MSE (captures crisp harmonics!)
            double targetEnergy = 1e-6;
            for (int t = rfSkip; t < T; t++) targetEnergy += (double) target[t] * target[t];
            float invN = (float) (2.0 / targetEnergy);

            float[] dY = new float[T];
            for (int t = rfSkip; t < T; t++) {
                float e = yPred[t] - target[t];
                dY[t] += invN * e;
                // First-order pre-emphasis loss (0.85) for sharp guitar transient & harmonic accuracy
                if (t > rfSkip) {
                    float pe = (yPred[t] - 0.85f * yPred[t - 1]) - (target[t] - 0.85f * target[t - 1]);
                    dY[t] += 0.35f * invN * pe;
                    dY[t - 1] -= 0.35f * 0.85f * invN * pe;
                }
            }

            // Backprop!
            Arrays.fill(grad, 0f);
            float[] gRech = new float[CH];
            float[][][][] gConvW = new float[L][CH][CH][KERNEL];
            float[][] gConvB = new float[L][CH];
            float[][] gMixinW = new float[L][CH];
            float[][][] gL1x1W = new float[L][CH][CH];
            float[][] gL1x1B = new float[L][CH];
            float[] gHeadW = new float[CH];

            float[][] dHeadSum = new float[CH][T];
            for (int c = 0; c < CH; c++) {
                float acc = 0f;
                float hw = headW[c] * HEAD_SCALE;
                float[] hc = headSum[c];
                float[] dh = dHeadSum[c];
                for (int t = 0; t < T; t++) {
                    acc += dY[t] * HEAD_SCALE * hc[t];
                    dh[t] = dY[t] * hw;
                }
                gHeadW[c] = acc;
            }

            float[][] dNext = new float[CH][T]; // Zero at top of residual stack
            for (int l = L - 1; l >= 0; l--) {
                int dil = DILATIONS[l];
                float[][] in = layerIn[l];
                float[][] act = zAct[l];

                // dAct from skip connection + layer1x1
                float[][] dAct = new float[CH][T];
                for (int c = 0; c < CH; c++) {
                    System.arraycopy(dHeadSum[c], 0, dAct[c], 0, T);
                }
                for (int o = 0; o < CH; o++) {
                    float[] dno = dNext[o];
                    float gb = 0f;
                    for (int t = 0; t < T; t++) gb += dno[t];
                    gL1x1B[l][o] = gb;
                    for (int i = 0; i < CH; i++) {
                        float w = l1x1W[l][o][i];
                        float[] ai = act[i];
                        float[] dai = dAct[i];
                        float gw = 0f;
                        for (int t = 0; t < T; t++) {
                            gw += dno[t] * ai[t];
                            dai[t] += dno[t] * w;
                        }
                        gL1x1W[l][o][i] = gw;
                    }
                }

                // Backprop through tanh: dZ = dAct * (1 - a^2)
                float[][] dZ = new float[CH][T];
                for (int o = 0; o < CH; o++) {
                    float[] ao = act[o];
                    float[] dao = dAct[o];
                    float[] dzo = dZ[o];
                    float gb = 0f, gm = 0f;
                    for (int t = 0; t < T; t++) {
                        float a = ao[t];
                        float dz = dao[t] * (1.0f - a * a);
                        dzo[t] = dz;
                        gb += dz;
                        gm += dz * x[t];
                    }
                    gConvB[l][o] = gb;
                    gMixinW[l][o] = gm;
                }

                // Residual path starts with dIn = dNext
                float[][] dIn = new float[CH][T];
                for (int c = 0; c < CH; c++) System.arraycopy(dNext[c], 0, dIn[c], 0, T);

                // Backprop through dilated Conv1D
                int lb0 = 2 * dil;
                int lb1 = dil;
                for (int o = 0; o < CH; o++) {
                    float[] dzo = dZ[o];
                    for (int i = 0; i < CH; i++) {
                        float[] ini = in[i];
                        float[] dini = dIn[i];
                        float w0 = convW[l][o][i][0];
                        float w1 = convW[l][o][i][1];
                        float w2 = convW[l][o][i][2];
                        float gw0 = 0f, gw1 = 0f, gw2 = 0f;
                        for (int t = 0; t < T; t++) {
                            float dz = dzo[t];
                            gw2 += dz * ini[t];
                            dini[t] += dz * w2;
                            if (t >= lb1) {
                                gw1 += dz * ini[t - lb1];
                                dini[t - lb1] += dz * w1;
                            }
                            if (t >= lb0) {
                                gw0 += dz * ini[t - lb0];
                                dini[t - lb0] += dz * w0;
                            }
                        }
                        gConvW[l][o][i][0] = gw0;
                        gConvW[l][o][i][1] = gw1;
                        gConvW[l][o][i][2] = gw2;
                    }
                }
                dNext = dIn;
            }

            // Rechannel grad
            for (int c = 0; c < CH; c++) {
                float g = 0f;
                float[] dnc = dNext[c];
                for (int t = 0; t < T; t++) g += dnc[t] * x[t];
                gRech[c] = g;
            }

            // Pack grads + Adam update with gradient clipping
            int p = 0;
            for (int o = 0; o < CH; o++) grad[p++] = gRech[o];
            for (int l = 0; l < L; l++) {
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++)
                        for (int k = 0; k < KERNEL; k++) grad[p++] = gConvW[l][o][i][k];
                for (int o = 0; o < CH; o++) grad[p++] = gConvB[l][o];
                for (int o = 0; o < CH; o++) grad[p++] = gMixinW[l][o];
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++) grad[p++] = gL1x1W[l][o][i];
                for (int o = 0; o < CH; o++) grad[p++] = gL1x1B[l][o];
            }
            for (int i = 0; i < CH; i++) grad[p++] = gHeadW[i];

            adamT++;
            float beta1 = 0.9f, beta2 = 0.999f, eps = 1e-8f;
            float bc1 = (float) (1.0 - Math.pow(beta1, adamT));
            float bc2 = (float) (1.0 - Math.pow(beta2, adamT));
            double normSq = 0;
            for (float g : grad) normSq += g * g;
            float clip = normSq > 25.0 ? (float) (5.0 / Math.sqrt(normSq)) : 1.0f;

            float[] stepDelta = new float[numParams];
            for (int i = 0; i < numParams; i++) {
                float g = grad[i] * clip;
                m[i] = beta1 * m[i] + (1f - beta1) * g;
                v[i] = beta2 * v[i] + (1f - beta2) * g * g;
                float mHat = m[i] / bc1;
                float vHat = v[i] / bc2;
                stepDelta[i] = lr * mHat / ((float) Math.sqrt(vHat) + eps);
            }

            p = 0;
            for (int o = 0; o < CH; o++) rechW[o] -= stepDelta[p++];
            for (int l = 0; l < L; l++) {
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++)
                        for (int k = 0; k < KERNEL; k++) convW[l][o][i][k] -= stepDelta[p++];
                for (int o = 0; o < CH; o++) convB[l][o] -= stepDelta[p++];
                for (int o = 0; o < CH; o++) mixinW[l][o] -= stepDelta[p++];
                for (int o = 0; o < CH; o++)
                    for (int i = 0; i < CH; i++) l1x1W[l][o][i] -= stepDelta[p++];
                for (int o = 0; o < CH; o++) l1x1B[l][o] -= stepDelta[p++];
            }
            for (int i = 0; i < CH; i++) headW[i] -= stepDelta[p++];
        }

        float evalEsr(float[] x, float[] target) {
            int T = x.length;
            int skip = 280;
            float[][] cur = new float[CH][T];
            float[][] next = new float[CH][T];
            float[][] headSum = new float[CH][T];
            for (int c = 0; c < CH; c++)
                for (int t = 0; t < T; t++) cur[c][t] = rechW[c] * x[t];
            for (int l = 0; l < L; l++) {
                int dil = DILATIONS[l];
                float[][] act = new float[CH][T];
                for (int o = 0; o < CH; o++) {
                    for (int t = 0; t < T; t++) act[o][t] = convB[l][o] + mixinW[l][o] * x[t];
                    for (int i = 0; i < CH; i++) {
                        float w0 = convW[l][o][i][0], w1 = convW[l][o][i][1], w2 = convW[l][o][i][2];
                        for (int t = 0; t < T; t++) {
                            float s = w2 * cur[i][t];
                            if (t >= dil) s += w1 * cur[i][t - dil];
                            if (t >= 2 * dil) s += w0 * cur[i][t - 2 * dil];
                            act[o][t] += s;
                        }
                    }
                    for (int t = 0; t < T; t++) {
                        act[o][t] = (float) Math.tanh(act[o][t]);
                        headSum[o][t] += act[o][t];
                    }
                }
                for (int o = 0; o < CH; o++) {
                    for (int t = 0; t < T; t++) next[o][t] = cur[o][t] + l1x1B[l][o];
                    for (int i = 0; i < CH; i++)
                        for (int t = 0; t < T; t++) next[o][t] += l1x1W[l][o][i] * act[i][t];
                }
                float[][] tmp = cur; cur = next; next = tmp;
            }
            double err = 0, eng = 1e-9;
            for (int t = skip; t < T; t++) {
                float y = 0;
                for (int c = 0; c < CH; c++) y += headW[c] * HEAD_SCALE * headSum[c][t];
                double d = y - target[t];
                err += d * d;
                eng += (double) target[t] * target[t];
            }
            return (float) (err / eng);
        }
    }

    private static String buildNamJson(String name, float[] weights, double loudnessDb) {
        StringBuilder sb = new StringBuilder(weights.length * 14 + 512);
        sb.append("{\n");
        sb.append("  \"version\": \"0.5.4\",\n");
        sb.append("  \"metadata\": {\n");
        sb.append("    \"name\": \"").append(name).append("\",\n");
        sb.append("    \"author\": \"Create: Media Systems (Original Built-in Capture)\",\n");
        sb.append("    \"loudness\": ").append(String.format(Locale.ROOT, "%.3f", loudnessDb)).append(",\n");
        sb.append("    \"input_level_dbu\": 12.0,\n");
        sb.append("    \"output_level_dbu\": 12.0\n");
        sb.append("  },\n");
        sb.append("  \"architecture\": \"WaveNet\",\n");
        sb.append("  \"sample_rate\": ").append(SAMPLE_RATE).append(",\n");
        sb.append("  \"config\": {\n");
        sb.append("    \"layers\": [\n");
        sb.append("      {\n");
        sb.append("        \"input_size\": 1,\n");
        sb.append("        \"condition_size\": 1,\n");
        sb.append("        \"head_size\": 1,\n");
        sb.append("        \"channels\": ").append(CH).append(",\n");
        sb.append("        \"kernel_size\": ").append(KERNEL).append(",\n");
        sb.append("        \"dilations\": [1, 2, 4, 8, 16, 32, 64],\n");
        sb.append("        \"activation\": \"Tanh\",\n");
        sb.append("        \"gated\": false,\n");
        sb.append("        \"head_bias\": false\n");
        sb.append("      }\n");
        sb.append("    ],\n");
        sb.append("    \"head\": null,\n");
        sb.append("    \"head_scale\": ").append(HEAD_SCALE).append("\n");
        sb.append("  },\n");
        sb.append("  \"weights\": [");
        for (int i = 0; i < weights.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.6g", weights[i]));
        }
        sb.append("]\n}\n");
        return sb.toString();
    }

    // ==================== 3. Minimum-Phase Guitar Cabinet IR Synthesizer ====================

    private record CabSpec(double resHz, double resDb, double hpHz,
                           double dipHz, double dipDb,
                           double midHz, double midDb,
                           double presHz, double presDb,
                           double lpHz, double lpOrder,
                           double boxReflect, long seed) {}

    private static void generateCabinetIr(String fileName, CabSpec c) throws IOException {
        int fftSize = 2048;
        double[] logMag = new double[fftSize];
        for (int k = 0; k <= fftSize / 2; k++) {
            double f = (double) k * SAMPLE_RATE / fftSize;
            double db = 0.0;
            // Steep speaker low-end rolloff below cab tuning
            if (f < c.hpHz) {
                double r = Math.max(f, 8.0) / c.hpHz;
                db += 24.0 * Math.log10(r);
            }
            // Cabinet/cone resonance peak
            db += bellDb(f, c.resHz, 0.36, c.resDb);
            // Mid scoop / box notch
            db += bellDb(f, c.dipHz, 0.55, c.dipDb);
            // Speaker cone vocal presence peak (e.g. V30 2.5kHz / G12EVH 1.95kHz)
            db += bellDb(f, c.midHz, 0.42, c.midDb);
            // Upper cone edge / SM57 bite
            db += bellDb(f, c.presHz, 0.32, c.presDb);
            // Steep mechanical speaker cone HF rolloff (eliminates harsh fizzy aliasing above ~5 kHz!)
            if (f > c.lpHz * 0.72) {
                double ratio = f / c.lpHz;
                db -= 10.0 * c.lpOrder * Math.log10(1.0 + Math.pow(ratio, 4.0));
            }
            // Micro cone breakup ripples (natural speaker comb structure)
            db += 1.4 * Math.sin(f / 420.0 + c.seed) * Math.exp(-Math.pow((f - 2800) / 1900.0, 2.0));
            double lin = Math.max(1e-5, Math.pow(10.0, db / 20.0));
            logMag[k] = Math.log(lin);
            if (k > 0 && k < fftSize / 2) logMag[fftSize - k] = logMag[k];
        }

        // Cepstral minimum-phase conversion: real cepstrum -> causal fold -> exp -> IFFT
        double[] cRe = Arrays.copyOf(logMag, fftSize);
        double[] cIm = new double[fftSize];
        fft(cRe, cIm, true);
        // Causal lifter: keep 0, double [1..N/2-1], keep N/2, zero [N/2+1..N-1]
        for (int i = 1; i < fftSize / 2; i++) {
            cRe[i] *= 2.0;
            cIm[i] *= 2.0;
        }
        for (int i = fftSize / 2 + 1; i < fftSize; i++) {
            cRe[i] = 0.0;
            cIm[i] = 0.0;
        }
        fft(cRe, cIm, false);
        double[] hRe = new double[fftSize];
        double[] hIm = new double[fftSize];
        for (int i = 0; i < fftSize; i++) {
            double mag = Math.exp(cRe[i]);
            hRe[i] = mag * Math.cos(cIm[i]);
            hIm[i] = mag * Math.sin(cIm[i]);
        }
        fft(hRe, hIm, true);

        // Add subtle realistic cabinet enclosure / mic stand early reflections (2–16 ms)
        int irLen = 1024;
        float[] ir = new float[irLen];
        for (int i = 0; i < irLen; i++) ir[i] = (float) hRe[i];
        Random rng = new Random(c.seed);
        int[] tapMs = {2, 3, 5, 7, 10, 14};
        for (int m = 0; m < tapMs.length; m++) {
            int delay = (int) ((tapMs[m] + rng.nextDouble() * 0.9) * SAMPLE_RATE / 1000.0);
            float gain = (float) (c.boxReflect * Math.pow(0.62, m) * (m % 2 == 0 ? 1.0 : -0.85));
            for (int i = 0; i + delay < irLen && i < 256; i++) {
                ir[i + delay] += ir[i] * gain;
            }
        }
        // Cosine tail fade + unit L2 energy normalization (avoiding clipping in 24-bit WAV)
        for (int i = irLen - 96; i < irLen; i++) {
            double w = 0.5 * (1.0 + Math.cos(Math.PI * (i - (irLen - 96)) / 96.0));
            ir[i] *= (float) w;
        }
        double peak = 1e-9;
        for (float v : ir) peak = Math.max(peak, Math.abs(v));
        float scale = (float) (0.85 / peak);
        for (int i = 0; i < irLen; i++) ir[i] *= scale;

        byte[] wav = encodeWav24(ir, SAMPLE_RATE);
        Files.write(IR_OUT.resolve(fileName), wav);
        System.out.printf(Locale.ROOT, "  %-28s  taps = %d  bytes = %d%n", fileName, irLen, wav.length);
    }

    private static double bellDb(double f, double center, double widthOct, double gainDb) {
        if (f <= 1.0) return 0.0;
        double oct = Math.log(f / center) / Math.log(2.0);
        return gainDb * Math.exp(-0.5 * (oct / widthOct) * (oct / widthOct));
    }

    private static void fft(double[] re, double[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >>> 1;
            for (; (j & bit) != 0; bit >>>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = re[i]; re[i] = re[j]; re[j] = tr;
                double ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = (inverse ? 2.0 : -2.0) * Math.PI / len;
            double wLenR = Math.cos(ang), wLenI = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wr = 1.0, wi = 0.0;
                int half = len >>> 1;
                for (int j = 0; j < half; j++) {
                    int u = i + j, v = u + half;
                    double tr = wr * re[v] - wi * im[v];
                    double ti = wr * im[v] + wi * re[v];
                    re[v] = re[u] - tr;
                    im[v] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                    double nwr = wr * wLenR - wi * wLenI;
                    wi = wr * wLenI + wi * wLenR;
                    wr = nwr;
                }
            }
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                re[i] /= n;
                im[i] /= n;
            }
        }
    }

    private static byte[] encodeWav24(float[] samples, int sampleRate) {
        int dataBytes = samples.length * 3;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(0x46464952);
        buf.putInt(36 + dataBytes);
        buf.putInt(0x45564157);
        buf.putInt(0x20746D66);
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) 1);
        buf.putInt(sampleRate);
        buf.putInt(sampleRate * 3);
        buf.putShort((short) 3);
        buf.putShort((short) 24);
        buf.putInt(0x61746164);
        buf.putInt(dataBytes);
        for (float s : samples) {
            int v = (int) Math.round(Math.max(-1.0, Math.min(1.0, s)) * 8388607.0);
            buf.put((byte) (v & 0xFF));
            buf.put((byte) ((v >>> 8) & 0xFF));
            buf.put((byte) ((v >>> 16) & 0xFF));
        }
        return buf.array();
    }

    private static final class Biquad {
        final double b0, b1, b2, a1, a2;
        double x1, x2, y1, y2;

        Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0; this.b1 = b1 / a0; this.b2 = b2 / a0;
            this.a1 = a1 / a0; this.a2 = a2 / a0;
        }

        double next(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }

        static Biquad highPass(double f0, double q) {
            double w = 2 * Math.PI * f0 / SAMPLE_RATE, c = Math.cos(w), a = Math.sin(w) / (2 * q);
            return new Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + a, -2 * c, 1 - a);
        }

        static Biquad lowPass(double f0, double q) {
            double w = 2 * Math.PI * f0 / SAMPLE_RATE, c = Math.cos(w), a = Math.sin(w) / (2 * q);
            return new Biquad((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + a, -2 * c, 1 - a);
        }

        static Biquad peak(double f0, double q, double gainDb) {
            double A = Math.pow(10, gainDb / 40.0), w = 2 * Math.PI * f0 / SAMPLE_RATE;
            double c = Math.cos(w), a = Math.sin(w) / (2 * q);
            return new Biquad(1 + a * A, -2 * c, 1 - a * A, 1 + a / A, -2 * c, 1 - a / A);
        }

        static Biquad lowShelf(double f0, double q, double gainDb) {
            double A = Math.pow(10, gainDb / 40.0), w = 2 * Math.PI * f0 / SAMPLE_RATE;
            double c = Math.cos(w), a = Math.sin(w) / (2 * q), s = 2 * Math.sqrt(A) * a;
            return new Biquad(A * ((A + 1) - (A - 1) * c + s), 2 * A * ((A - 1) - (A + 1) * c),
                    A * ((A + 1) - (A - 1) * c - s), (A + 1) + (A - 1) * c + s,
                    -2 * ((A - 1) + (A + 1) * c), (A + 1) + (A - 1) * c - s);
        }

        static Biquad highShelf(double f0, double q, double gainDb) {
            double A = Math.pow(10, gainDb / 40.0), w = 2 * Math.PI * f0 / SAMPLE_RATE;
            double c = Math.cos(w), a = Math.sin(w) / (2 * q), s = 2 * Math.sqrt(A) * a;
            return new Biquad(A * ((A + 1) + (A - 1) * c + s), -2 * A * ((A - 1) + (A + 1) * c),
                    A * ((A + 1) + (A - 1) * c - s), (A + 1) - (A - 1) * c + s,
                    2 * ((A - 1) - (A + 1) * c), (A + 1) - (A - 1) * c - s);
        }
    }
}
