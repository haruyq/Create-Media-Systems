package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonObject;
import java.util.Arrays;

/**
 * Pure Java 21 Neural Amp Modeler Linear (FIR) implementation matching {@code NeuralAmpModelerCore/NAM/linear.cpp}.
 * Uses direct dot-product convolution for short kernels (<= 256 taps) and zero-allocation partitioned FFT
 * convolution via {@link CabinetIrConvolver} for long impulse responses.
 */
public final class NamLinear implements NamModel {
    private final Metadata metadata;
    private final int inChannels;
    private final int outChannels;
    private final int receptiveField;
    private final float[][] kernels;
    private final float[] biases;

    public NamLinear(Metadata metadata, JsonObject config, float[] weights) {
        this.metadata = metadata;
        this.receptiveField = config.get("receptive_field").getAsInt();
        boolean hasBias = config.get("bias").getAsBoolean();
        this.inChannels = config.has("in_channels") ? config.get("in_channels").getAsInt() : 1;
        this.outChannels = config.has("out_channels") ? config.get("out_channels").getAsInt() : 1;
        if (inChannels != outChannels && inChannels != 1 && outChannels != 1) {
            throw new IllegalArgumentException("Linear requires equal channel counts or 1 in/out channel");
        }
        int numKernels = (inChannels == outChannels) ? 1 : Math.max(inChannels, outChannels);
        int numBiases = (inChannels == outChannels) ? 1 : outChannels;
        int coeffCount = receptiveField * numKernels;
        int expected = coeffCount + (hasBias ? numBiases : 0);
        if (weights.length != expected) {
            throw new IllegalArgumentException("Linear weight mismatch: expected " + expected + ", got " + weights.length);
        }
        this.kernels = new float[numKernels][receptiveField];
        for (int k = 0; k < numKernels; k++) {
            System.arraycopy(weights, k * receptiveField, kernels[k], 0, receptiveField);
        }
        this.biases = new float[outChannels];
        if (hasBias) {
            for (int ch = 0; ch < outChannels; ch++) {
                biases[ch] = weights[coeffCount + (numBiases == 1 ? 0 : ch)];
            }
        }
    }

    @Override
    public Metadata metadata() {
        return metadata;
    }

    @Override
    public int inputChannels() {
        return inChannels;
    }

    @Override
    public int outputChannels() {
        return outChannels;
    }

    @Override
    public int prewarmSamples() {
        return receptiveField;
    }

    @Override
    public Instance createInstance(int maxFrames) {
        return new LinearInstance(this);
    }

    private static final class LinearInstance implements Instance {
        private final NamLinear model;
        private final int paths;
        private final boolean useFft;
        private final CabinetIrConvolver[] convolvers;
        private final float[][] directRing;
        private final int[] directPos;
        private final float[] scratch = new float[2048];
        private final float[][] monoInWrap = new float[1][];
        private final float[][] monoOutWrap = new float[1][];

        LinearInstance(NamLinear model) {
            this.model = model;
            this.paths = Math.max(model.inChannels, model.outChannels);
            this.useFft = model.receptiveField > 256;
            if (useFft) {
                this.convolvers = new CabinetIrConvolver[paths];
                for (int p = 0; p < paths; p++) {
                    int kIdx = model.kernels.length == 1 ? 0 : p;
                    this.convolvers[p] = new CabinetIrConvolver(model.kernels[kIdx]);
                }
                this.directRing = null;
                this.directPos = null;
            } else {
                this.convolvers = null;
                this.directRing = new float[paths][model.receptiveField];
                this.directPos = new int[paths];
            }
        }

        @Override
        public NamModel model() {
            return model;
        }

        @Override
        public void reset() {
            if (useFft) {
                for (CabinetIrConvolver c : convolvers) c.reset();
            } else {
                for (int p = 0; p < paths; p++) {
                    Arrays.fill(directRing[p], 0.0f);
                    directPos[p] = 0;
                }
            }
        }

        @Override
        public void process(float[] in, float[] out, int frames) {
            monoInWrap[0] = in;
            monoOutWrap[0] = out;
            processMulti(monoInWrap, monoOutWrap, frames);
        }

        @Override
        public void processMulti(float[][] in, float[][] out, int frames) {
            for (int ch = 0; ch < model.outChannels; ch++) {
                Arrays.fill(out[ch], 0, frames, model.biases[ch]);
            }
            for (int p = 0; p < paths; p++) {
                int inCh = model.inChannels == 1 ? 0 : p;
                int outCh = model.outChannels == 1 ? 0 : p;
                if (useFft) {
                    int offset = 0;
                    while (offset < frames) {
                        int n = Math.min(frames - offset, scratch.length);
                        convolvers[p].processBlock(in[inCh], offset, scratch, 0, n);
                        for (int i = 0; i < n; i++) out[outCh][offset + i] += scratch[i];
                        offset += n;
                    }
                } else {
                    int kIdx = model.kernels.length == 1 ? 0 : p;
                    float[] k = model.kernels[kIdx];
                    int rf = model.receptiveField;
                    float[] ring = directRing[p];
                    int pos = directPos[p];
                    for (int f = 0; f < frames; f++) {
                        ring[pos] = in[inCh][f];
                        // Standard causal convolution: y[n] = sum_{t=0}^{rf-1} h[t] * x[n - t]
                        float sum = 0.0f;
                        int idx = pos;
                        for (int t = 0; t < rf; t++) {
                            sum += k[t] * ring[idx];
                            if (--idx < 0) idx = rf - 1;
                        }
                        out[outCh][f] += sum;
                        if (++pos >= rf) pos = 0;
                    }
                    directPos[p] = pos;
                }
            }
        }
    }
}
