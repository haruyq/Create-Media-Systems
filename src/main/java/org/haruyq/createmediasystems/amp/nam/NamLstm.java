package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonObject;

/**
 * Pure Java 21 Neural Amp Modeler LSTM implementation matching {@code NeuralAmpModelerCore/NAM/lstm.cpp}.
 * Zero allocations during {@link Instance#process(float[], float[], int)}.
 */
public final class NamLstm implements NamModel {
    private static final class CellWeights {
        final int inputSize;
        final int hiddenSize;
        // Row-major [4*H][inputSize + H]: gate rows [i: 0..H, f: H..2H, g: 2H..3H, o: 3H..4H]
        final float[] w;
        final float[] b;
        final float[] initH;
        final float[] initC;

        CellWeights(int inputSize, int hiddenSize, float[] weights, int[] cursor) {
            this.inputSize = inputSize;
            this.hiddenSize = hiddenSize;
            int cols = inputSize + hiddenSize;
            int rows = 4 * hiddenSize;
            this.w = new float[rows * cols];
            for (int i = 0; i < w.length; i++) w[i] = weights[cursor[0]++];
            this.b = new float[rows];
            for (int i = 0; i < rows; i++) b[i] = weights[cursor[0]++];
            this.initH = new float[hiddenSize];
            for (int i = 0; i < hiddenSize; i++) initH[i] = weights[cursor[0]++];
            this.initC = new float[hiddenSize];
            for (int i = 0; i < hiddenSize; i++) initC[i] = weights[cursor[0]++];
        }
    }

    private final Metadata metadata;
    private final int inputSize;
    private final int outputSize;
    private final int hiddenSize;
    private final CellWeights[] layers;
    private final float[] headWeight; // [outputSize][hiddenSize]
    private final float[] headBias;   // [outputSize]

    public NamLstm(Metadata metadata, JsonObject config, float[] weights) {
        this.metadata = metadata;
        int numLayers = config.get("num_layers").getAsInt();
        this.inputSize = config.has("input_size") ? config.get("input_size").getAsInt() : 1;
        this.outputSize = config.has("output_size") ? config.get("output_size").getAsInt() : 1;
        this.hiddenSize = config.get("hidden_size").getAsInt();

        int[] cursor = {0};
        this.layers = new CellWeights[numLayers];
        for (int i = 0; i < numLayers; i++) {
            int inDim = (i == 0) ? inputSize : hiddenSize;
            this.layers[i] = new CellWeights(inDim, hiddenSize, weights, cursor);
        }
        this.headWeight = new float[outputSize * hiddenSize];
        for (int i = 0; i < headWeight.length; i++) headWeight[i] = weights[cursor[0]++];
        this.headBias = new float[outputSize];
        for (int i = 0; i < outputSize; i++) headBias[i] = weights[cursor[0]++];

        if (cursor[0] != weights.length) {
            throw new IllegalArgumentException("LSTM weight count mismatch: consumed "
                    + cursor[0] + " of " + weights.length);
        }
    }

    @Override
    public Metadata metadata() {
        return metadata;
    }

    @Override
    public int inputChannels() {
        return inputSize;
    }

    @Override
    public int outputChannels() {
        return outputSize;
    }

    @Override
    public int prewarmSamples() {
        double sr = metadata.expectedSampleRate();
        return sr > 0 ? (int) Math.ceil(0.5 * sr) : 24000;
    }

    @Override
    public Instance createInstance(int maxFrames) {
        return new LstmInstance(this);
    }

    private static final class LstmInstance implements Instance {
        private final NamLstm model;
        // Per-layer concatenated [x ; h] buffer and cell state c
        private final float[][] xh;
        private final float[][] cState;
        private final float[] gates;
        private final float[] inSample;
        private final float[][] monoInWrap = new float[1][];
        private final float[][] monoOutWrap = new float[1][];

        LstmInstance(NamLstm model) {
            this.model = model;
            int n = model.layers.length;
            this.xh = new float[n][];
            this.cState = new float[n][];
            for (int i = 0; i < n; i++) {
                CellWeights cell = model.layers[i];
                this.xh[i] = new float[cell.inputSize + cell.hiddenSize];
                this.cState[i] = new float[cell.hiddenSize];
            }
            this.gates = new float[4 * model.hiddenSize];
            this.inSample = new float[model.inputSize];
            reset();
        }

        @Override
        public NamModel model() {
            return model;
        }

        @Override
        public void reset() {
            for (int i = 0; i < model.layers.length; i++) {
                CellWeights cell = model.layers[i];
                java.util.Arrays.fill(xh[i], 0, cell.inputSize, 0.0f);
                System.arraycopy(cell.initH, 0, xh[i], cell.inputSize, cell.hiddenSize);
                System.arraycopy(cell.initC, 0, cState[i], 0, cell.hiddenSize);
            }
            // Brief prewarm (2048 samples ≈ 42ms settles LSTM hidden state cleanly without startup lag)
            int warm = Math.min(model.prewarmSamples(), 2048);
            float[] z = new float[model.inputSize];
            for (int i = 0; i < warm; i++) {
                stepSample(z);
            }
        }

        @Override
        public void process(float[] in, float[] out, int frames) {
            if (model.inputSize == 1 && model.outputSize == 1) {
                for (int f = 0; f < frames; f++) {
                    inSample[0] = in[f];
                    out[f] = stepSampleMono(inSample);
                }
                return;
            }
            monoInWrap[0] = in;
            monoOutWrap[0] = out;
            processMulti(monoInWrap, monoOutWrap, frames);
        }

        @Override
        public void processMulti(float[][] in, float[][] out, int frames) {
            final int inCh = model.inputSize;
            final int outCh = model.outputSize;
            final int hSize = model.hiddenSize;
            final int lastLayer = model.layers.length - 1;
            final int lastHOff = model.layers[lastLayer].inputSize;
            final float[] lastXh = xh[lastLayer];
            for (int f = 0; f < frames; f++) {
                for (int c = 0; c < inCh; c++) inSample[c] = in[c][f];
                stepSample(inSample);
                for (int o = 0; o < outCh; o++) {
                    float sum = model.headBias[o];
                    int wOff = o * hSize;
                    for (int h = 0; h < hSize; h++) {
                        sum += model.headWeight[wOff + h] * lastXh[lastHOff + h];
                    }
                    out[o][f] = sum;
                }
            }
        }

        private float stepSampleMono(float[] sample) {
            stepSample(sample);
            int lastLayer = model.layers.length - 1;
            CellWeights last = model.layers[lastLayer];
            float[] lastXh = xh[lastLayer];
            float sum = model.headBias[0];
            for (int h = 0; h < last.hiddenSize; h++) {
                sum += model.headWeight[h] * lastXh[last.inputSize + h];
            }
            return sum;
        }

        private void stepSample(float[] sample) {
            final int hSize = model.hiddenSize;
            final int iOff = 0;
            final int fOff = hSize;
            final int gOff = 2 * hSize;
            final int oOff = 3 * hSize;

            for (int l = 0; l < model.layers.length; l++) {
                CellWeights cell = model.layers[l];
                float[] curXh = xh[l];
                int inDim = cell.inputSize;
                if (l == 0) {
                    System.arraycopy(sample, 0, curXh, 0, inDim);
                } else {
                    CellWeights prev = model.layers[l - 1];
                    System.arraycopy(xh[l - 1], prev.inputSize, curXh, 0, hSize);
                }

                int cols = inDim + hSize;
                int rows = 4 * hSize;
                float[] w = cell.w;
                float[] b = cell.b;
                for (int r = 0; r < rows; r++) {
                    float acc = b[r];
                    int rowOff = r * cols;
                    for (int col = 0; col < cols; col++) {
                        acc += w[rowOff + col] * curXh[col];
                    }
                    gates[r] = acc;
                }

                float[] c = cState[l];
                for (int h = 0; h < hSize; h++) {
                    float ig = NamActivation.sigmoidLut(gates[iOff + h]);
                    float fg = NamActivation.sigmoidLut(gates[fOff + h]);
                    float gg = NamActivation.tanhLut(gates[gOff + h]);
                    float og = NamActivation.sigmoidLut(gates[oOff + h]);
                    float nextC = fg * c[h] + ig * gg;
                    c[h] = nextC;
                    curXh[inDim + h] = og * NamActivation.tanhLut(nextC);
                }
            }
        }
    }
}
