package org.haruyq.createmediasystems.amp.nam;

import java.util.Arrays;

/**
 * Immutable 1x1 pointwise convolution matching {@code nam::Conv1x1} in {@code dsp.cpp}.
 * Operates on channel-major buffers {@code buf[ch * stride + f]} so the inner frame loop
 * auto-vectorizes cleanly under HotSpot C2 AVX2/FMA.
 */
public final class NamConv1x1 {
    public final int inChannels;
    public final int outChannels;
    public final int groups;
    public final boolean hasBias;
    public final boolean isDepthwise;

    // Non-depthwise: weight[o * inChannels + i] (block-diagonal zeros outside group) or compact per group.
    private final float[] weight;
    private final float[] depthwiseWeight;
    private final float[] bias;

    public NamConv1x1(int inChannels, int outChannels, boolean hasBias, int groups, float[] weights, int[] cursor) {
        if (inChannels % groups != 0 || outChannels % groups != 0) {
            throw new IllegalArgumentException("Conv1x1 channels must be divisible by groups: in="
                    + inChannels + " out=" + outChannels + " groups=" + groups);
        }
        this.inChannels = inChannels;
        this.outChannels = outChannels;
        this.groups = groups;
        this.hasBias = hasBias;
        this.isDepthwise = (groups == inChannels && inChannels == outChannels);

        if (isDepthwise) {
            this.depthwiseWeight = new float[inChannels];
            for (int c = 0; c < inChannels; c++) {
                this.depthwiseWeight[c] = weights[cursor[0]++];
            }
            this.weight = null;
        } else {
            this.depthwiseWeight = null;
            int outPerGroup = outChannels / groups;
            int inPerGroup = inChannels / groups;
            this.weight = new float[groups * outPerGroup * inPerGroup];
            // Exact nam::Conv1x1::set_weights_ layout: [group][out_in_group][in_in_group]
            int dst = 0;
            for (int g = 0; g < groups; g++) {
                for (int i = 0; i < outPerGroup; i++) {
                    for (int j = 0; j < inPerGroup; j++) {
                        this.weight[dst++] = weights[cursor[0]++];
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

    /**
     * Computes {@code out = W * in + b} on channel-major buffers.
     * {@code in} starts at channel {@code inChOffset} (usually 0) with row stride {@code inStride}.
     * {@code out} starts at channel 0 with row stride {@code outStride}.
     */
    public void process(float[] in, int inChOffset, int inStride, float[] out, int outStride, int frames) {
        if (isDepthwise) {
            for (int c = 0; c < inChannels; c++) {
                float w = depthwiseWeight[c];
                int iOff = (inChOffset + c) * inStride;
                int oOff = c * outStride;
                if (hasBias) {
                    float b = bias[c];
                    for (int f = 0; f < frames; f++) out[oOff + f] = w * in[iOff + f] + b;
                } else {
                    for (int f = 0; f < frames; f++) out[oOff + f] = w * in[iOff + f];
                }
            }
            return;
        }

        int outPerGroup = outChannels / groups;
        int inPerGroup = inChannels / groups;
        int wIdx = 0;
        for (int g = 0; g < groups; g++) {
            int outBase = g * outPerGroup;
            int inBase = inChOffset + g * inPerGroup;
            for (int oi = 0; oi < outPerGroup; oi++) {
                int oCh = outBase + oi;
                int oOff = oCh * outStride;
                if (hasBias) {
                    Arrays.fill(out, oOff, oOff + frames, bias[oCh]);
                } else {
                    Arrays.fill(out, oOff, oOff + frames, 0.0f);
                }
                for (int ii = 0; ii < inPerGroup; ii++) {
                    float w = weight[wIdx++];
                    int iOff = (inBase + ii) * inStride;
                    for (int f = 0; f < frames; f++) {
                        out[oOff + f] += w * in[iOff + f];
                    }
                }
            }
        }
    }

    /** Adds {@code W * in + b} into {@code out} without overwriting existing values. */
    public void processAccumulate(float[] in, int inChOffset, int inStride, float[] out, int outStride, int frames) {
        if (isDepthwise) {
            for (int c = 0; c < inChannels; c++) {
                float w = depthwiseWeight[c];
                int iOff = (inChOffset + c) * inStride;
                int oOff = c * outStride;
                if (hasBias) {
                    float b = bias[c];
                    for (int f = 0; f < frames; f++) out[oOff + f] += w * in[iOff + f] + b;
                } else {
                    for (int f = 0; f < frames; f++) out[oOff + f] += w * in[iOff + f];
                }
            }
            return;
        }

        int outPerGroup = outChannels / groups;
        int inPerGroup = inChannels / groups;
        int wIdx = 0;
        for (int g = 0; g < groups; g++) {
            int outBase = g * outPerGroup;
            int inBase = inChOffset + g * inPerGroup;
            for (int oi = 0; oi < outPerGroup; oi++) {
                int oCh = outBase + oi;
                int oOff = oCh * outStride;
                if (hasBias) {
                    float b = bias[oCh];
                    for (int f = 0; f < frames; f++) out[oOff + f] += b;
                }
                for (int ii = 0; ii < inPerGroup; ii++) {
                    float w = weight[wIdx++];
                    int iOff = (inBase + ii) * inStride;
                    for (int f = 0; f < frames; f++) {
                        out[oOff + f] += w * in[iOff + f];
                    }
                }
            }
        }
    }
}
