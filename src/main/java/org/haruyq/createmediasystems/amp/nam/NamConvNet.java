package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Java 21 Neural Amp Modeler ConvNet implementation matching {@code NeuralAmpModelerCore/NAM/convnet.cpp}.
 */
public final class NamConvNet implements NamModel {
    private static final class BatchNorm {
        final float[] scale;
        final float[] loc;

        BatchNorm(int dim, float[] weights, int[] cursor) {
            float[] mean = new float[dim];
            float[] var = new float[dim];
            float[] weight = new float[dim];
            float[] bias = new float[dim];
            for (int i = 0; i < dim; i++) mean[i] = weights[cursor[0]++];
            for (int i = 0; i < dim; i++) var[i] = weights[cursor[0]++];
            for (int i = 0; i < dim; i++) weight[i] = weights[cursor[0]++];
            for (int i = 0; i < dim; i++) bias[i] = weights[cursor[0]++];
            float eps = weights[cursor[0]++];

            this.scale = new float[dim];
            this.loc = new float[dim];
            for (int i = 0; i < dim; i++) {
                this.scale[i] = (float) (weight[i] / Math.sqrt(eps + var[i]));
                this.loc[i] = bias[i] - this.scale[i] * mean[i];
            }
        }

        void apply(float[] buf, int stride, int frames) {
            for (int c = 0; c < scale.length; c++) {
                float s = scale[c];
                float l = loc[c];
                int off = c * stride;
                for (int f = 0; f < frames; f++) {
                    buf[off + f] = buf[off + f] * s + l;
                }
            }
        }
    }

    private static final class Block {
        final NamConv1D conv;
        @Nullable final BatchNorm batchNorm;
        final NamActivation activation;

        Block(int inCh, int outCh, int dilation, boolean doBatchNorm, NamActivation act, int groups,
              float[] weights, int[] cursor) {
            this.conv = new NamConv1D(inCh, outCh, 2, !doBatchNorm, dilation, groups, weights, cursor);
            this.batchNorm = doBatchNorm ? new BatchNorm(outCh, weights, cursor) : null;
            this.activation = act;
        }
    }

    private final Metadata metadata;
    private final int inChannels;
    private final int outChannels;
    private final Block[] blocks;
    private final NamConv1x1 head;
    private final int prewarmSamples;

    public NamConvNet(Metadata metadata, JsonObject config, float[] weights) {
        this.metadata = metadata;
        int channels = config.get("channels").getAsInt();
        boolean batchNorm = config.get("batchnorm").getAsBoolean();
        int groups = config.has("groups") ? config.get("groups").getAsInt() : 1;
        this.inChannels = config.has("in_channels") ? config.get("in_channels").getAsInt() : 1;
        this.outChannels = config.has("out_channels") ? config.get("out_channels").getAsInt() : 1;
        NamActivation act = NamActivation.fromJson(config.get("activation"));
        JsonArray dilArr = config.getAsJsonArray("dilations");

        int[] cursor = {0};
        this.blocks = new Block[dilArr.size()];
        int rf = 1;
        for (int i = 0; i < blocks.length; i++) {
            int dil = dilArr.get(i).getAsInt();
            int inCh = (i == 0) ? inChannels : channels;
            int g = (i == 0) ? 1 : groups;
            this.blocks[i] = new Block(inCh, channels, dil, batchNorm, act, g, weights, cursor);
            rf += dil;
        }
        this.head = new NamConv1x1(channels, outChannels, true, 1, weights, cursor);
        if (cursor[0] != weights.length) {
            throw new IllegalArgumentException("ConvNet weight count mismatch: consumed "
                    + cursor[0] + " of " + weights.length);
        }
        this.prewarmSamples = rf;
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
        return prewarmSamples;
    }

    @Override
    public Instance createInstance(int maxFrames) {
        return new ConvNetInstance(this, Math.max(64, maxFrames));
    }

    private static final class ConvNetInstance implements Instance {
        private final NamConvNet model;
        private final int maxFrames;
        private final NamConv1D.State[] states;
        private final float[] bufA;
        private final float[] bufB;
        private final float[][] monoInWrap = new float[1][];
        private final float[][] monoOutWrap = new float[1][];

        ConvNetInstance(NamConvNet model, int maxFrames) {
            this.model = model;
            this.maxFrames = maxFrames;
            this.states = new NamConv1D.State[model.blocks.length];
            int maxCh = Math.max(model.inChannels, model.outChannels);
            for (int i = 0; i < model.blocks.length; i++) {
                states[i] = model.blocks[i].conv.createState(maxFrames);
                maxCh = Math.max(maxCh, model.blocks[i].conv.outChannels);
            }
            this.bufA = new float[maxCh * maxFrames];
            this.bufB = new float[maxCh * maxFrames];
            reset();
        }

        @Override
        public NamModel model() {
            return model;
        }

        @Override
        public void reset() {
            for (NamConv1D.State s : states) s.clear();
            int remaining = model.prewarmSamples;
            float[][] zIn = new float[model.inChannels][maxFrames];
            float[][] zOut = new float[model.outChannels][maxFrames];
            while (remaining > 0) {
                int n = Math.min(remaining, maxFrames);
                processChunk(zIn, zOut, 0, n);
                remaining -= n;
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
            int offset = 0;
            while (offset < frames) {
                int chunk = Math.min(frames - offset, maxFrames);
                processChunk(in, out, offset, chunk);
                offset += chunk;
            }
        }

        private void processChunk(float[][] in, float[][] out, int offset, int frames) {
            final int stride = maxFrames;
            for (int c = 0; c < model.inChannels; c++) {
                System.arraycopy(in[c], offset, bufA, c * stride, frames);
            }
            float[] src = bufA;
            float[] dst = bufB;
            for (int i = 0; i < model.blocks.length; i++) {
                Block block = model.blocks[i];
                states[i].process(src, stride, dst, stride, frames);
                if (block.batchNorm != null) {
                    block.batchNorm.apply(dst, stride, frames);
                }
                block.activation.applyChannelMajor(dst, 0, block.conv.outChannels, stride, frames);
                float[] tmp = src;
                src = dst;
                dst = tmp;
            }
            model.head.process(src, 0, stride, dst, stride, frames);
            for (int c = 0; c < model.outChannels; c++) {
                System.arraycopy(dst, c * stride, out[c], offset, frames);
            }
        }
    }
}
