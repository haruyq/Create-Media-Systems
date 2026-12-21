package org.haruyq.createmediasystems.amp.nam;

import java.util.Arrays;

/**
 * Immutable causal dilated 1D convolution matching {@code nam::Conv1D} in {@code conv1d.cpp}.
 * <p>
 * Runtime state ({@link State}) stores a contiguous per-channel lookback + block buffer so every
 * kernel tap reads a linear slice with zero modulo/wrap branches — letting HotSpot C2 auto-vectorize
 * the inner frame loop cleanly.
 */
public final class NamConv1D {
    public final int inChannels;
    public final int outChannels;
    public final int kernelSize;
    public final int dilation;
    public final int groups;
    public final boolean hasBias;
    public final boolean isDepthwise;
    public final int lookback;

    // Non-depthwise: weight[k][g * outPerGroup * inPerGroup + oi * inPerGroup + ii]
    private final float[][] weightByTap;
    // Depthwise: depthwiseWeight[k][c]
    private final float[][] depthwiseWeight;
    private final float[] bias;

    public NamConv1D(int inChannels, int outChannels, int kernelSize, boolean hasBias, int dilation, int groups,
                     float[] weights, int[] cursor) {
        if (inChannels % groups != 0 || outChannels % groups != 0) {
            throw new IllegalArgumentException("Conv1D channels must be divisible by groups: in="
                    + inChannels + " out=" + outChannels + " groups=" + groups);
        }
        if (kernelSize < 1 || dilation < 1) {
            throw new IllegalArgumentException("Invalid Conv1D kernel=" + kernelSize + " dilation=" + dilation);
        }
        this.inChannels = inChannels;
        this.outChannels = outChannels;
        this.kernelSize = kernelSize;
        this.dilation = dilation;
        this.groups = groups;
        this.hasBias = hasBias;
        this.isDepthwise = (groups == inChannels && inChannels == outChannels);
        this.lookback = (kernelSize - 1) * dilation;

        if (isDepthwise) {
            this.depthwiseWeight = new float[kernelSize][inChannels];
            this.weightByTap = null;
            // Exact conv1d.cpp layout: for c in 0..channels: for k in 0..kernelSize
            for (int c = 0; c < inChannels; c++) {
                for (int k = 0; k < kernelSize; k++) {
                    this.depthwiseWeight[k][c] = weights[cursor[0]++];
                }
            }
        } else {
            int outPerGroup = outChannels / groups;
            int inPerGroup = inChannels / groups;
            this.weightByTap = new float[kernelSize][groups * outPerGroup * inPerGroup];
            this.depthwiseWeight = null;
            // Exact conv1d.cpp layout: for g: for oi: for ii: for k
            int flat = 0;
            for (int g = 0; g < groups; g++) {
                for (int oi = 0; oi < outPerGroup; oi++) {
                    for (int ii = 0; ii < inPerGroup; ii++) {
                        for (int k = 0; k < kernelSize; k++) {
                            this.weightByTap[k][flat] = weights[cursor[0]++];
                        }
                        flat++;
                    }
                }
            }
        }

        if (hasBias) {
            this.bias = new float[outChannels];
            for (int o = 0; o < outChannels; o++) {
                this.bias[o] = weights[cursor[0]++];
            }
        } else {
            this.bias = null;
        }
    }

    public State createState(int maxFrames) {
        return new State(this, maxFrames);
    }

    /** Per-instance mutable lookback buffer for streaming causal convolution. */
    public static final class State {
        private final NamConv1D conv;
        private final int histLen;
        private final int bufStride;
        // history[c * bufStride + 0 .. histLen + maxFrames - 1]
        private final float[] history;
        private float[] cachedPrewarm;

        State(NamConv1D conv, int maxFrames) {
            this.conv = conv;
            this.histLen = conv.lookback;
            this.bufStride = histLen + maxFrames;
            this.history = new float[conv.inChannels * bufStride];
        }

        public void clear() {
            Arrays.fill(history, 0.0f);
        }

        public void cachePrewarm() {
            if (histLen == 0) return;
            if (cachedPrewarm == null) {
                cachedPrewarm = new float[conv.inChannels * histLen];
            }
            for (int c = 0; c < conv.inChannels; c++) {
                System.arraycopy(history, c * bufStride, cachedPrewarm, c * histLen, histLen);
            }
        }

        public boolean restorePrewarm() {
            if (histLen == 0) return true;
            if (cachedPrewarm == null) return false;
            for (int c = 0; c < conv.inChannels; c++) {
                System.arraycopy(cachedPrewarm, c * histLen, history, c * bufStride, histLen);
            }
            return true;
        }

        /**
         * Streams {@code frames} samples from channel-major {@code in} into channel-major {@code out}.
         * Zero allocations.
         */
        public void process(float[] in, int inStride, float[] out, int outStride, int frames) {
            // Fast path when kernelSize == 1 (pure pointwise Conv1x1, no history copy needed!)
            if (histLen == 0) {
                processKernel1(in, inStride, out, outStride, frames);
                return;
            }

            // Copy incoming frames right after the histLen lookback region for every input channel.
            for (int c = 0; c < conv.inChannels; c++) {
                System.arraycopy(in, c * inStride, history, c * bufStride + histLen, frames);
            }

            if (conv.isDepthwise) {
                for (int c = 0; c < conv.inChannels; c++) {
                    int oOff = c * outStride;
                    if (conv.hasBias) {
                        Arrays.fill(out, oOff, oOff + frames, conv.bias[c]);
                    } else {
                        Arrays.fill(out, oOff, oOff + frames, 0.0f);
                    }
                    int chBase = c * bufStride;
                    for (int k = 0; k < conv.kernelSize; k++) {
                        int tapOffset = chBase + histLen - conv.dilation * (conv.kernelSize - 1 - k);
                        float w = conv.depthwiseWeight[k][c];
                        for (int f = 0; f < frames; f++) {
                            out[oOff + f] += w * history[tapOffset + f];
                        }
                    }
                }
            } else {
                int outPerGroup = conv.outChannels / conv.groups;
                int inPerGroup = conv.inChannels / conv.groups;
                for (int o = 0; o < conv.outChannels; o++) {
                    int oOff = o * outStride;
                    if (conv.hasBias) {
                        Arrays.fill(out, oOff, oOff + frames, conv.bias[o]);
                    } else {
                        Arrays.fill(out, oOff, oOff + frames, 0.0f);
                    }
                }
                for (int k = 0; k < conv.kernelSize; k++) {
                    int tapShift = histLen - conv.dilation * (conv.kernelSize - 1 - k);
                    float[] wk = conv.weightByTap[k];
                    int wIdx = 0;
                    for (int g = 0; g < conv.groups; g++) {
                        int outBase = g * outPerGroup;
                        int inBase = g * inPerGroup;
                        for (int oi = 0; oi < outPerGroup; oi++) {
                            int oOff = (outBase + oi) * outStride;
                            for (int ii = 0; ii < inPerGroup; ii++) {
                                float w = wk[wIdx++];
                                int iOff = (inBase + ii) * bufStride + tapShift;
                                for (int f = 0; f < frames; f++) {
                                    out[oOff + f] += w * history[iOff + f];
                                }
                            }
                        }
                    }
                }
            }

            // Shift newest histLen samples to the start of each channel's history for the next block.
            for (int c = 0; c < conv.inChannels; c++) {
                int base = c * bufStride;
                System.arraycopy(history, base + frames, history, base, histLen);
            }
        }

        private void processKernel1(float[] in, int inStride, float[] out, int outStride, int frames) {
            if (conv.isDepthwise) {
                float[] w0 = conv.depthwiseWeight[0];
                for (int c = 0; c < conv.inChannels; c++) {
                    float w = w0[c];
                    int iOff = c * inStride;
                    int oOff = c * outStride;
                    if (conv.hasBias) {
                        float b = conv.bias[c];
                        for (int f = 0; f < frames; f++) out[oOff + f] = w * in[iOff + f] + b;
                    } else {
                        for (int f = 0; f < frames; f++) out[oOff + f] = w * in[iOff + f];
                    }
                }
                return;
            }
            int outPerGroup = conv.outChannels / conv.groups;
            int inPerGroup = conv.inChannels / conv.groups;
            float[] w0 = conv.weightByTap[0];
            int wIdx = 0;
            for (int g = 0; g < conv.groups; g++) {
                int outBase = g * outPerGroup;
                int inBase = g * inPerGroup;
                for (int oi = 0; oi < outPerGroup; oi++) {
                    int oCh = outBase + oi;
                    int oOff = oCh * outStride;
                    if (conv.hasBias) {
                        Arrays.fill(out, oOff, oOff + frames, conv.bias[oCh]);
                    } else {
                        Arrays.fill(out, oOff, oOff + frames, 0.0f);
                    }
                    for (int ii = 0; ii < inPerGroup; ii++) {
                        float w = w0[wIdx++];
                        int iOff = (inBase + ii) * inStride;
                        for (int f = 0; f < frames; f++) {
                            out[oOff + f] += w * in[iOff + f];
                        }
                    }
                }
            }
        }
    }
}
