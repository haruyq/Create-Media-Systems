package org.haruyq.createmediasystems.amp.nam;

/**
 * Feature-wise Linear Modulation (FiLM) matching {@code nam::FiLM} in {@code film.h}.
 * Computes {@code scale, shift = Conv1x1(condition)} and applies {@code out = in * scale (+ shift)}.
 */
public final class NamFiLM {
    public final int conditionDim;
    public final int inputDim;
    public final boolean shift;
    private final NamConv1x1 condToScaleShift;

    public NamFiLM(int conditionDim, int inputDim, boolean shift, int groups, float[] weights, int[] cursor) {
        this.conditionDim = conditionDim;
        this.inputDim = inputDim;
        this.shift = shift;
        this.condToScaleShift = new NamConv1x1(conditionDim, (shift ? 2 : 1) * inputDim, true, groups, weights, cursor);
    }

    /**
     * Out-of-place FiLM modulation. {@code scratch} must hold at least {@code (shift ? 2 : 1) * inputDim * stride} floats.
     */
    public void process(float[] in, int inStride, float[] cond, int condStride,
                        float[] out, int outStride, float[] scratch, int frames) {
        condToScaleShift.process(cond, 0, condStride, scratch, outStride, frames);
        if (shift) {
            for (int c = 0; c < inputDim; c++) {
                int iOff = c * inStride;
                int oOff = c * outStride;
                int sOff = c * outStride;
                int bOff = (c + inputDim) * outStride;
                for (int f = 0; f < frames; f++) {
                    out[oOff + f] = in[iOff + f] * scratch[sOff + f] + scratch[bOff + f];
                }
            }
        } else {
            for (int c = 0; c < inputDim; c++) {
                int iOff = c * inStride;
                int oOff = c * outStride;
                int sOff = c * outStride;
                for (int f = 0; f < frames; f++) {
                    out[oOff + f] = in[iOff + f] * scratch[sOff + f];
                }
            }
        }
    }

    /** In-place FiLM modulation on the first {@code inputDim} channels of {@code data}. */
    public void processInPlace(float[] data, int stride, float[] cond, int condStride, float[] scratch, int frames) {
        process(data, stride, cond, condStride, data, stride, scratch, frames);
    }
}
