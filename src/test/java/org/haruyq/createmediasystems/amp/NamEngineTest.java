package org.haruyq.createmediasystems.amp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.haruyq.createmediasystems.amp.nam.CabinetIrConvolver;
import org.haruyq.createmediasystems.amp.nam.NamAssetLibrary;
import org.haruyq.createmediasystems.amp.nam.NamLoader;
import org.haruyq.createmediasystems.amp.nam.NamModel;
import org.haruyq.createmediasystems.amp.nam.WavIrLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the Pure Java 21 Neural Amp Modeler (NAM) engine (WaveNet, LSTM, ConvNet, Linear),
 * zero-latency Hybrid Direct + Partitioned FFT Cabinet IR Convolver, WAV IR loader/resampler,
 * and all 9 bundled .nam models + 5 bundled 48 kHz .wav cabinet IRs.
 */
final class NamEngineTest {
    private static final String[] BUNDLED_NAMS = {
            "builtin:jc_120_clean",
            "builtin:twin_reverb_clean",
            "builtin:jcm800_2203",
            "builtin:dual_rectifier_clean",
            "builtin:dual_rectifier_vintage",
            "builtin:dual_rectifier_modern",
            "builtin:evh_5150_green",
            "builtin:evh_5150_blue",
            "builtin:evh_5150_red"
    };

    private static final String[] BUNDLED_IRS = {
            "builtin:jc120_2x12",
            "builtin:twin_2x12_jensen",
            "builtin:marshall_1960a_4x12",
            "builtin:mesa_recto_4x12_v30",
            "builtin:evh_5150_4x12_g12evh"
    };

    @Test
    void linearShortAndLongMatchDirectConvolutionExactly() {
        // 1. Short 5-tap Linear model with bias (direct path <= 256 taps)
        float[] hShort = {0.8f, -0.35f, 0.22f, -0.11f, 0.07f};
        float bias = 0.05f;
        StringBuilder sb = new StringBuilder();
        sb.append("{\"version\":\"0.5.4\",\"architecture\":\"Linear\",\"config\":{\"receptive_field\":5,\"bias\":true},\"weights\":[");
        for (float v : hShort) sb.append(v).append(',');
        sb.append(bias).append("]}");

        NamModel shortModel = NamLoader.parse(sb.toString());
        NamModel.Instance inst = shortModel.createInstance(64);
        float[] x = randomSignal(200, 1234L);
        float[] y = new float[x.length];
        inst.process(x, y, x.length);
        float[] ref = directConvolve(x, hShort, bias);
        for (int i = 0; i < x.length; i++) {
            assertEquals(ref[i], y[i], 1e-5f, "Short Linear mismatch at sample " + i);
        }

        // 2. Long 600-tap Linear model with bias (triggers FFT path > 256 taps) across awkward chunk sizes!
        float[] hLong = randomSignal(600, 5678L);
        for (int i = 0; i < hLong.length; i++) hLong[i] *= (float) Math.exp(-i / 180.0);
        StringBuilder sbLong = new StringBuilder();
        sbLong.append("{\"version\":\"0.5.4\",\"architecture\":\"Linear\",\"config\":{\"receptive_field\":600,\"bias\":true},\"weights\":[");
        for (float v : hLong) sbLong.append(v).append(',');
        sbLong.append(-0.03f).append("]}");

        NamModel longModel = NamLoader.parse(sbLong.toString());
        NamModel.Instance longInst = longModel.createInstance(512);
        float[] xLong = randomSignal(2200, 91011L);
        float[] yLong = new float[xLong.length];
        int[] chunks = {137, 960, 411, 1, 256, 435};
        int pos = 0;
        for (int c : chunks) {
            float[] inChunk = new float[c];
            float[] outChunk = new float[c];
            System.arraycopy(xLong, pos, inChunk, 0, c);
            longInst.process(inChunk, outChunk, c);
            System.arraycopy(outChunk, 0, yLong, pos, c);
            pos += c;
        }
        assertEquals(xLong.length, pos);
        float[] refLong = directConvolve(xLong, hLong, -0.03f);
        for (int i = 0; i < xLong.length; i++) {
            assertEquals(refLong[i], yLong[i], 1e-4f, "Long FFT Linear mismatch at sample " + i);
        }
    }

    @Test
    void cabinetIrConvolverMatchesDirectAcrossArbitraryBlockSizes() {
        float[] ir = randomSignal(1024, 42L);
        for (int i = 0; i < ir.length; i++) ir[i] *= (float) Math.exp(-i / 220.0);
        float[] x = randomSignal(3000, 99L);
        float[] expected = directConvolve(x, ir, 0.0f);

        CabinetIrConvolver conv = new CabinetIrConvolver(ir);
        float[] actual = new float[x.length];
        // Include CMS's exact 960-sample frame size plus unaligned primes and single-sample calls
        int[] chunks = {1, 17, 128, 960, 256, 311, 960, 367};
        int pos = 0;
        for (int c : chunks) {
            conv.processBlock(x, pos, actual, pos, c);
            pos += c;
        }
        assertEquals(x.length, pos);

        for (int i = 0; i < x.length; i++) {
            assertEquals(expected[i], actual[i], 1.5e-4f, "CabinetIrConvolver mismatch at sample " + i);
        }

        // Also verify in-place processing after reset()
        conv.reset();
        float[] inPlace = x.clone();
        conv.process(inPlace, inPlace, inPlace.length);
        for (int i = 0; i < x.length; i++) {
            assertEquals(expected[i], inPlace[i], 1.5e-4f, "In-place convolver mismatch at sample " + i);
        }
    }

    @Test
    void wavIrLoaderRoundTripAndResample() throws Exception {
        float[] ir = new float[1024];
        ir[0] = 0.7f;
        for (int i = 1; i < ir.length; i++) {
            ir[i] = (float) (0.35 * Math.exp(-i / 140.0) * Math.sin(i * 0.19));
        }

        byte[] wav48 = WavIrLoader.encodeWav24(ir, 48_000);
        float[] decoded = WavIrLoader.parse(wav48);
        assertEquals(1024, decoded.length);

        double energy = 0.0;
        double dot = 0.0;
        double origEnergy = 0.0;
        for (int i = 0; i < ir.length; i++) {
            energy += (double) decoded[i] * decoded[i];
            origEnergy += (double) ir[i] * ir[i];
            dot += (double) decoded[i] * ir[i];
        }
        assertEquals(1.0, energy, 1e-4, "Decoded IR should be unit L2 energy normalized");
        double corr = dot / Math.sqrt(energy * origEnergy);
        assertTrue(corr > 0.9999, "24-bit WAV round-trip correlation should exceed 0.9999, got " + corr);

        // Verify 44.1 kHz -> 48 kHz cubic resampling
        byte[] wav44 = WavIrLoader.encodeWav24(ir, 44_100);
        float[] resampled = WavIrLoader.parse(wav44);
        int expectedLen = (int) Math.ceil(1024 * (48_000.0 / 44_100.0));
        assertEquals(expectedLen, resampled.length);
        double resEnergy = 0.0;
        for (float v : resampled) {
            assertTrue(Float.isFinite(v));
            resEnergy += (double) v * v;
        }
        assertEquals(1.0, resEnergy, 1e-4);
    }

    @Test
    void lstmMatchesAnalyticalRecurrence() {
        // 1-layer LSTM with input_size=1, hidden_size=2, expected_sample_rate=4 (so prewarm = 2 samples)
        // Weights: W [8 x 3], b [8], init_h [2], init_c [2], head_w [2], head_b [1] = 24 + 8 + 2 + 2 + 2 + 1 = 39
        float[] W = {
                0.5f, 0.1f, -0.2f,  // i0
                -0.3f, 0.2f, 0.4f,  // i1
                0.2f, 0.3f, 0.1f,   // f0
                0.1f, -0.2f, 0.3f,  // f1
                0.7f, -0.1f, 0.2f,  // g0
                -0.6f, 0.25f, -0.1f,// g1
                0.4f, 0.15f, 0.05f, // o0
                -0.2f, 0.1f, 0.35f  // o1
        };
        float[] b = {0.1f, -0.1f, 0.5f, 0.4f, 0.0f, 0.05f, 0.2f, -0.15f};
        float[] initH = {0.0f, 0.0f};
        float[] initC = {0.0f, 0.0f};
        float[] headW = {0.9f, -0.7f};
        float headB = 0.02f;

        StringBuilder sb = new StringBuilder();
        sb.append("{\"version\":\"0.5.4\",\"architecture\":\"LSTM\",\"sample_rate\":4,")
                .append("\"config\":{\"num_layers\":1,\"input_size\":1,\"hidden_size\":2},\"weights\":[");
        appendFloats(sb, W); sb.append(',');
        appendFloats(sb, b); sb.append(',');
        appendFloats(sb, initH); sb.append(',');
        appendFloats(sb, initC); sb.append(',');
        appendFloats(sb, headW); sb.append(',');
        sb.append(headB).append("]}");

        NamModel model = NamLoader.parse(sb.toString());
        NamModel.Instance inst = model.createInstance(32);

        // Reference recurrence including the 2-sample silence prewarm (ceil(0.5 * 4) = 2)
        double[] h = {0.0, 0.0};
        double[] c = {0.0, 0.0};
        for (int w = 0; w < 2; w++) stepLstmRef(0.0, W, b, h, c);

        float[] x = {0.4f, -0.6f, 0.9f, 0.1f, -0.35f, 0.75f};
        float[] y = new float[x.length];
        inst.process(x, y, x.length);
        for (int n = 0; n < x.length; n++) {
            stepLstmRef(x[n], W, b, h, c);
            double ref = headB + headW[0] * h[0] + headW[1] * h[1];
            assertEquals(ref, y[n], 2e-3, "LSTM sample " + n + " mismatch");
        }
    }

    @Test
    void convNetWithBatchNormMatchesReference() {
        // 1-layer ConvNet: channels=2, dilations=[1], batchnorm=true, activation=Tanh
        // Block0 conv (1->2, k=2, bias=false): 4 weights [c0k0, c0k1, c1k0, c1k1]
        // BatchNorm (dim=2): mean[2], var[2], weight[2], bias[2], eps[1] = 9 weights
        // Head (2->1, bias=true): w[2], b[1] = 3 weights => total 16 weights
        float[] weights = {
                0.4f, 0.8f,  // ch0: k=0 (x[n-1]), k=1 (x[n])
                -0.3f, 0.6f, // ch1: k=0 (x[n-1]), k=1 (x[n])
                0.1f, -0.2f, // bn mean
                0.25f, 0.99f,// bn var
                1.2f, 0.8f,  // bn weight
                0.05f, -0.1f,// bn bias
                0.01f,       // bn eps
                0.7f, -0.5f, // head w
                0.03f        // head b
        };
        StringBuilder sb = new StringBuilder();
        sb.append("{\"version\":\"0.5.4\",\"architecture\":\"ConvNet\",")
                .append("\"config\":{\"channels\":2,\"dilations\":[1],\"batchnorm\":true,\"activation\":\"Tanh\"},\"weights\":[");
        appendFloats(sb, weights);
        sb.append("]}");

        NamModel model = NamLoader.parse(sb.toString());
        NamModel.Instance inst = model.createInstance(32);

        float[] x = {0.5f, -0.4f, 0.8f, -0.2f, 0.3f};
        float[] y = new float[x.length];
        inst.process(x, y, x.length);

        double s0 = 1.2 / Math.sqrt(0.01 + 0.25);
        double l0 = 0.05 - s0 * 0.1;
        double s1 = 0.8 / Math.sqrt(0.01 + 0.99);
        double l1 = -0.1 - s1 * (-0.2);

        for (int n = 0; n < x.length; n++) {
            double xPrev = n > 0 ? x[n - 1] : 0.0;
            double xCur = x[n];
            double c0 = Math.tanh((0.4 * xPrev + 0.8 * xCur) * s0 + l0);
            double c1 = Math.tanh((-0.3 * xPrev + 0.6 * xCur) * s1 + l1);
            double expected = 0.7 * c0 - 0.5 * c1 + 0.03;
            assertEquals(expected, y[n], 2e-3, "ConvNet sample " + n + " mismatch");
        }
    }

    @Test
    void waveNetStandardGatedBlendedAndFilmAreNumericallySoundAndChunkInvariant() {
        // 1. Standard 1-layer WaveNet (channels=2, k=2, dil=1, gating=none, Tanh) vs analytical formula
        // Weight order:
        // rechannel(1->2, no bias): [r0, r1]
        // layer0.conv(2->2, k=2, bias): 2*2*2 + 2 = 10
        // layer0.input_mixin(1->2, no bias): 2
        // layer0.layer1x1(2->2, bias): 4 + 2 = 6
        // head_rechannel(2->1, k=1, no bias): 2
        // head_scale: 1
        // Total = 2 + 10 + 2 + 6 + 2 + 1 = 23 weights
        float[] w = {
                0.6f, -0.4f,                                   // rechannel
                0.2f, 0.5f, -0.1f, 0.3f,                       // conv out0: in0(k0,k1), in1(k0,k1)
                -0.25f, 0.4f, 0.35f, -0.2f,                    // conv out1: in0(k0,k1), in1(k0,k1)
                0.05f, -0.04f,                                 // conv bias
                0.3f, -0.2f,                                   // input_mixin
                0.5f, 0.1f, -0.15f, 0.45f, 0.02f, -0.01f,      // layer1x1 + bias
                0.8f, -0.6f,                                   // head_rechannel
                0.9f                                           // head_scale
        };
        StringBuilder sb = new StringBuilder();
        sb.append("{\"version\":\"0.5.4\",\"architecture\":\"WaveNet\",\"config\":{\"layers\":[{")
                .append("\"input_size\":1,\"condition_size\":1,\"head_size\":1,\"channels\":2,\"kernel_size\":2,")
                .append("\"dilations\":[1],\"activation\":\"Tanh\",\"gated\":false,\"head_bias\":false")
                .append("}],\"head\":null,\"head_scale\":0.9},\"weights\":[");
        appendFloats(sb, w);
        sb.append("]}");

        NamModel wn = NamLoader.parse(sb.toString());
        NamModel.Instance instFull = wn.createInstance(64);
        float[] x = {0.4f, -0.7f, 0.3f, 0.9f, -0.5f, 0.2f};
        float[] yFull = new float[x.length];
        instFull.process(x, yFull, x.length);

        for (int n = 0; n < x.length; n++) {
            double xPrev = n > 0 ? x[n - 1] : 0.0;
            double xCur = x[n];
            double rcPrev0 = 0.6 * xPrev, rcPrev1 = -0.4 * xPrev;
            double rcCur0 = 0.6 * xCur, rcCur1 = -0.4 * xCur;
            double z0 = 0.2 * rcPrev0 + 0.5 * rcCur0 - 0.1 * rcPrev1 + 0.3 * rcCur1 + 0.05 + 0.3 * xCur;
            double z1 = -0.25 * rcPrev0 + 0.4 * rcCur0 + 0.35 * rcPrev1 - 0.2 * rcCur1 - 0.04 - 0.2 * xCur;
            double a0 = Math.tanh(z0);
            double a1 = Math.tanh(z1);
            double expected = (0.8 * a0 - 0.6 * a1) * 0.9;
            assertEquals(expected, yFull[n], 2e-3, "WaveNet sample " + n + " mismatch");
        }

        // 2. Verify chunk-size invariance on a larger multi-layer gated + FiLM WaveNet (v0.6 style)
        // channels=2, bottleneck=2, gating_mode=gated (zCh=4), conv_post_film (shift=true -> 2*zCh=8 + 8 bias), dilations=[1,2]
        int singleLayerWeights = (2 * 4 * 3 + 4) + (1 * 4) + (2 * 2 + 2) + (1 * 8 + 8); // 28 + 4 + 6 + 16 = 54
        int totalWeights = 2 + 2 * singleLayerWeights + 2 + 1; // 113
        float[] gatedW = randomSignal(totalWeights, 777L);
        for (int i = 0; i < gatedW.length; i++) gatedW[i] *= 0.35f;
        StringBuilder sbGated = new StringBuilder();
        sbGated.append("{\"version\":\"0.6.0\",\"architecture\":\"WaveNet\",\"config\":{\"layers\":[{")
                .append("\"input_size\":1,\"condition_size\":1,\"head_size\":1,\"channels\":2,\"kernel_size\":3,")
                .append("\"dilations\":[1,2],\"activation\":\"Tanh\",\"gating_mode\":\"gated\",")
                .append("\"secondary_activation\":\"Sigmoid\",\"conv_post_film\":{\"active\":true,\"shift\":true},")
                .append("\"head_bias\":false}],\"head\":null,\"head_scale\":1.0},\"weights\":[");
        appendFloats(sbGated, gatedW);
        sbGated.append("]}");

        NamModel gatedModel = NamLoader.parse(sbGated.toString());
        float[] sig = randomSignal(512, 888L);
        float[] outAll = new float[512];
        gatedModel.createInstance(512).process(sig, outAll, 512);

        NamModel.Instance instChunked = gatedModel.createInstance(64);
        float[] outChunked = new float[512];
        int[] splits = {13, 64, 19, 128, 7, 99, 182};
        int off = 0;
        for (int s : splits) {
            float[] inBuf = new float[s];
            float[] outBuf = new float[s];
            System.arraycopy(sig, off, inBuf, 0, s);
            instChunked.process(inBuf, outBuf, s);
            System.arraycopy(outBuf, 0, outChunked, off, s);
            off += s;
        }
        assertEquals(512, off);
        for (int i = 0; i < 512; i++) {
            assertTrue(Float.isFinite(outAll[i]));
            assertEquals(outAll[i], outChunked[i], 1e-5f, "Chunk invariance failed at " + i);
        }
    }

    @Test
    void allBundledNamModelsAndCabinetIrsLoadAndProcess() {
        float[] guitar = new float[1024];
        for (int i = 0; i < guitar.length; i++) {
            double t = i / 48_000.0;
            // Realistic E2 power-chord guitar excitation
            guitar[i] = (float) (0.28 * Math.sin(2 * Math.PI * 82.41 * t)
                    + 0.20 * Math.sin(2 * Math.PI * 123.47 * t)
                    + 0.14 * Math.sin(2 * Math.PI * 164.81 * t));
        }

        for (String namKey : BUNDLED_NAMS) {
            NamModel model = NamAssetLibrary.getNam(namKey);
            assertNotNull(model, "Bundled NAM model failed to load: " + namKey);
            assertEquals(48_000.0, model.metadata().expectedSampleRate(), 1.0, namKey);

            NamModel.Instance inst = model.createInstance(1024);
            float[] out = new float[1024];
            inst.process(guitar, out, 1024);

            double sumSq = 0.0;
            for (float v : out) {
                assertTrue(Float.isFinite(v), "Non-finite output from " + namKey);
                sumSq += (double) v * v;
            }
            double rms = Math.sqrt(sumSq / out.length);
            assertTrue(rms > 0.01 && rms < 4.0, "Unexpected RMS " + rms + " from " + namKey);
        }

        for (String irKey : BUNDLED_IRS) {
            float[] ir = NamAssetLibrary.getIr(irKey);
            assertNotNull(ir, "Bundled cabinet IR failed to load: " + irKey);
            assertTrue(ir.length >= 256 && ir.length <= WavIrLoader.MAX_TAPS, irKey);

            CabinetIrConvolver conv = new CabinetIrConvolver(ir);
            float[] out = new float[1024];
            conv.process(guitar, out, 1024);
            double sumSq = 0.0;
            for (float v : out) {
                assertTrue(Float.isFinite(v), "Non-finite IR output from " + irKey);
                sumSq += (double) v * v;
            }
            double rms = Math.sqrt(sumSq / out.length);
            assertTrue(rms > 0.01 && rms < 4.0, "Unexpected IR RMS " + rms + " from " + irKey);
        }
    }

    @Test
    void userAssetImportListsAndLoadsCustomNamAndWav(@TempDir Path tempDir) throws Exception {
        Path defaultRoot = Path.of("config", "create_media_systems");
        try {
            NamAssetLibrary.setConfigRoot(tempDir.resolve("cms_cfg"));

            Path externalNam = tempDir.resolve("custom_tone.nam");
            Files.writeString(externalNam,
                    "{\"version\":\"0.5.4\",\"architecture\":\"Linear\",\"sample_rate\":48000,"
                            + "\"config\":{\"receptive_field\":2,\"bias\":false},\"weights\":[0.8,0.2]}");
            Path externalWav = tempDir.resolve("custom_cab.wav");
            Files.write(externalWav, WavIrLoader.encodeWav24(new float[]{0.9f, -0.3f, 0.1f, 0.0f}, 48_000));

            String namKey = NamAssetLibrary.importExternalFile(externalNam);
            String wavKey = NamAssetLibrary.importExternalFile(externalWav);
            assertEquals("user:custom_tone.nam", namKey);
            assertEquals("user:custom_cab.wav", wavKey);

            List<String> nams = NamAssetLibrary.listUserNamModels();
            List<String> irs = NamAssetLibrary.listUserIrFiles();
            assertTrue(nams.contains(namKey));
            assertTrue(irs.contains(wavKey));

            NamAssetLibrary.clearCaches();
            assertNotNull(NamAssetLibrary.getNam(namKey));
            assertNotNull(NamAssetLibrary.getIr(wavKey));
        } finally {
            NamAssetLibrary.setConfigRoot(defaultRoot);
        }
    }

    private static float[] randomSignal(int n, long seed) {
        Random rng = new Random(seed);
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = (rng.nextFloat() * 2.0f - 1.0f) * 0.6f;
        return out;
    }

    private static float[] directConvolve(float[] x, float[] h, float bias) {
        float[] y = new float[x.length];
        for (int n = 0; n < x.length; n++) {
            double acc = bias;
            int lim = Math.min(h.length, n + 1);
            for (int k = 0; k < lim; k++) {
                acc += (double) h[k] * x[n - k];
            }
            y[n] = (float) acc;
        }
        return y;
    }

    private static void stepLstmRef(double x, float[] W, float[] b, double[] h, double[] c) {
        double[] xh = {x, h[0], h[1]};
        double[] g = new double[8];
        for (int r = 0; r < 8; r++) {
            double acc = b[r];
            for (int col = 0; col < 3; col++) acc += W[r * 3 + col] * xh[col];
            g[r] = acc;
        }
        for (int j = 0; j < 2; j++) {
            double ig = 1.0 / (1.0 + Math.exp(-g[j]));
            double fg = 1.0 / (1.0 + Math.exp(-g[2 + j]));
            double gg = Math.tanh(g[4 + j]);
            double og = 1.0 / (1.0 + Math.exp(-g[6 + j]));
            c[j] = fg * c[j] + ig * gg;
            h[j] = og * Math.tanh(c[j]);
        }
    }

    private static void appendFloats(StringBuilder sb, float[] arr) {
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(arr[i]);
        }
    }
}
