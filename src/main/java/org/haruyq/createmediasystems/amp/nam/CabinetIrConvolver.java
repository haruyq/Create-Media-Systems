package org.haruyq.createmediasystems.amp.nam;

import java.util.Arrays;

/**
 * Zero-allocation, true zero-latency real-time Hybrid Direct + Uniformly Partitioned Overlap-Add FFT Convolver
 * for 48 kHz guitar cabinet IRs and long linear FIR filters.
 * <p>
 * Partition 0 (the first {@value #BLOCK_SIZE} taps) is convolved directly in the time domain for exact
 * zero-sample latency regardless of host buffer size (1, 128, 256, 960, 1024, etc.), while the tail partitions
 * ({@code [128 .. 4096)}) run via Uniformly Partitioned Radix-2 FFT ({@code FFT_SIZE = 256}) with zero heap
 * allocations on the audio thread.
 */
public final class CabinetIrConvolver {
    private static final int BLOCK_SIZE = 128;
    private static final int FFT_SIZE = BLOCK_SIZE * 2; // 256
    private static final int LOG2_FFT = 8;
    private static final int MAX_IR_TAPS = 4096;

    // Precomputed bit-reversal indices and Radix-2 twiddle factors shared across all convolver instances
    private static final int[] BIT_REV = new int[FFT_SIZE];
    private static final float[] COS_TABLE = new float[FFT_SIZE / 2];
    private static final float[] SIN_TABLE = new float[FFT_SIZE / 2];

    static {
        for (int i = 0; i < FFT_SIZE; i++) {
            int rev = 0;
            int x = i;
            for (int b = 0; b < LOG2_FFT; b++) {
                rev = (rev << 1) | (x & 1);
                x >>>= 1;
            }
            BIT_REV[i] = rev;
        }
        for (int i = 0; i < FFT_SIZE / 2; i++) {
            double angle = -2.0 * Math.PI * i / FFT_SIZE;
            COS_TABLE[i] = (float) Math.cos(angle);
            SIN_TABLE[i] = (float) Math.sin(angle);
        }
    }

    // Direct partition 0: first up to BLOCK_SIZE (128) taps for exact zero latency
    private final int directTaps;
    private final float[] directKernel;
    private final float[] directRing; // double-buffered [2 * BLOCK_SIZE] for branchless contiguous dot product
    private int directPos = 0;

    // Tail partitions 1..numTailPartitions in frequency domain (covers taps [BLOCK_SIZE .. len))
    private final int numTailPartitions;
    private final float[][] irReal;
    private final float[][] irImag;
    private final float[][] fdlReal;
    private final float[][] fdlImag;
    private int fdlIndex = 0;

    // Time-domain block accumulation & overlap-add tail buffers
    private final float[] inBlock = new float[BLOCK_SIZE];
    private final float[] tailReady = new float[BLOCK_SIZE];
    private final float[] overlap = new float[BLOCK_SIZE];
    private int blockCursor = 0;

    // Reusable FFT scratch arrays (zero GC)
    private final float[] fftRe = new float[FFT_SIZE];
    private final float[] fftIm = new float[FFT_SIZE];
    private final float[] accRe = new float[FFT_SIZE];
    private final float[] accIm = new float[FFT_SIZE];

    public CabinetIrConvolver(float[] impulseResponse) {
        int len = Math.max(1, Math.min(impulseResponse.length, MAX_IR_TAPS));
        this.directTaps = Math.min(len, BLOCK_SIZE);
        this.directKernel = new float[directTaps];
        System.arraycopy(impulseResponse, 0, this.directKernel, 0, directTaps);
        this.directRing = new float[BLOCK_SIZE * 2];

        int tailLen = Math.max(0, len - BLOCK_SIZE);
        this.numTailPartitions = (tailLen + BLOCK_SIZE - 1) / BLOCK_SIZE;
        this.irReal = new float[numTailPartitions][FFT_SIZE];
        this.irImag = new float[numTailPartitions][FFT_SIZE];
        this.fdlReal = new float[numTailPartitions][FFT_SIZE];
        this.fdlImag = new float[numTailPartitions][FFT_SIZE];

        if (numTailPartitions > 0) {
            float[] re = new float[FFT_SIZE];
            float[] im = new float[FFT_SIZE];
            for (int p = 0; p < numTailPartitions; p++) {
                Arrays.fill(re, 0.0f);
                Arrays.fill(im, 0.0f);
                int start = BLOCK_SIZE + p * BLOCK_SIZE;
                int take = Math.min(BLOCK_SIZE, len - start);
                System.arraycopy(impulseResponse, start, re, 0, take);
                fft(re, im, false);
                System.arraycopy(re, 0, irReal[p], 0, FFT_SIZE);
                System.arraycopy(im, 0, irImag[p], 0, FFT_SIZE);
            }
        }
    }

    public int partitionCount() {
        return 1 + numTailPartitions;
    }

    public void reset() {
        Arrays.fill(directRing, 0.0f);
        directPos = 0;
        for (int p = 0; p < numTailPartitions; p++) {
            Arrays.fill(fdlReal[p], 0.0f);
            Arrays.fill(fdlImag[p], 0.0f);
        }
        Arrays.fill(inBlock, 0.0f);
        Arrays.fill(tailReady, 0.0f);
        Arrays.fill(overlap, 0.0f);
        fdlIndex = 0;
        blockCursor = 0;
    }

    /** Processes one sample with exact zero latency and zero allocations. */
    public float processSample(float sample) {
        // 1. Direct partition 0 (taps 0 .. directTaps - 1)
        directRing[directPos] = sample;
        directRing[directPos + BLOCK_SIZE] = sample;
        int start = directPos + BLOCK_SIZE;
        float y = 0.0f;
        for (int k = 0; k < directTaps; k++) {
            y += directKernel[k] * directRing[start - k];
        }
        if (++directPos == BLOCK_SIZE) directPos = 0;

        // 2. Partitioned FFT tail (taps BLOCK_SIZE .. len - 1)
        if (numTailPartitions > 0) {
            y += tailReady[blockCursor];
            inBlock[blockCursor] = sample;
            if (++blockCursor == BLOCK_SIZE) {
                convolveTailBlock();
                blockCursor = 0;
            }
        }
        return y;
    }

    /**
     * Exact zero-latency streaming block convolution for any block size {@code frames} (in-place safe).
     */
    public void processBlock(float[] in, int inOff, float[] out, int outOff, int frames) {
        final int taps = directTaps;
        final float[] kern = directKernel;
        final float[] ring = directRing;
        final boolean hasTail = numTailPartitions > 0;
        int dPos = directPos;
        int bCur = blockCursor;

        for (int i = 0; i < frames; i++) {
            float x = in[inOff + i];
            ring[dPos] = x;
            ring[dPos + BLOCK_SIZE] = x;
            int base = dPos + BLOCK_SIZE;
            float sum = 0.0f;
            int k = 0;
            for (; k + 3 < taps; k += 4) {
                sum += kern[k] * ring[base - k]
                        + kern[k + 1] * ring[base - k - 1]
                        + kern[k + 2] * ring[base - k - 2]
                        + kern[k + 3] * ring[base - k - 3];
            }
            for (; k < taps; k++) {
                sum += kern[k] * ring[base - k];
            }
            if (++dPos == BLOCK_SIZE) dPos = 0;

            if (hasTail) {
                sum += tailReady[bCur];
                inBlock[bCur] = x;
                if (++bCur == BLOCK_SIZE) {
                    convolveTailBlock();
                    bCur = 0;
                }
            }
            out[outOff + i] = sum;
        }
        directPos = dPos;
        blockCursor = bCur;
    }

    /** Convenience mono in-place / out-of-place helper for full arrays. */
    public void process(float[] in, float[] out, int frames) {
        processBlock(in, 0, out, 0, frames);
    }

    private void convolveTailBlock() {
        // Zero-pad input block [0..127] -> FFT_SIZE [0..255]
        System.arraycopy(inBlock, 0, fftRe, 0, BLOCK_SIZE);
        Arrays.fill(fftRe, BLOCK_SIZE, FFT_SIZE, 0.0f);
        Arrays.fill(fftIm, 0.0f);
        fft(fftRe, fftIm, false);

        // Store current block spectrum into FDL slot
        System.arraycopy(fftRe, 0, fdlReal[fdlIndex], 0, FFT_SIZE);
        System.arraycopy(fftIm, 0, fdlImag[fdlIndex], 0, FFT_SIZE);

        // Multiply-accumulate tail IR partitions (irReal[0] = taps 128..255, irReal[1] = taps 256..383, ...)
        Arrays.fill(accRe, 0.0f);
        Arrays.fill(accIm, 0.0f);
        for (int p = 0; p < numTailPartitions; p++) {
            int slot = fdlIndex - p;
            if (slot < 0) slot += numTailPartitions;
            float[] xRe = fdlReal[slot];
            float[] xIm = fdlImag[slot];
            float[] hRe = irReal[p];
            float[] hIm = irImag[p];
            for (int k = 0; k < FFT_SIZE; k++) {
                float xr = xRe[k], xi = xIm[k], hr = hRe[k], hi = hIm[k];
                accRe[k] += xr * hr - xi * hi;
                accIm[k] += xr * hi + xi * hr;
            }
        }

        // Inverse FFT -> overlap-add into tailReady & save second half into overlap
        fft(accRe, accIm, true);
        for (int i = 0; i < BLOCK_SIZE; i++) {
            tailReady[i] = accRe[i] + overlap[i];
            overlap[i] = accRe[BLOCK_SIZE + i];
        }

        if (++fdlIndex == numTailPartitions) fdlIndex = 0;
    }

    /** In-place iterative Radix-2 Cooley-Tukey FFT/IFFT (size = FFT_SIZE = 256). */
    private static void fft(float[] re, float[] im, boolean inverse) {
        for (int i = 0; i < FFT_SIZE; i++) {
            int j = BIT_REV[i];
            if (j > i) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        float sign = inverse ? -1.0f : 1.0f;
        for (int size = 2; size <= FFT_SIZE; size <<= 1) {
            int half = size >>> 1;
            int step = FFT_SIZE / size;
            for (int start = 0; start < FFT_SIZE; start += size) {
                int twiddleIdx = 0;
                for (int k = 0; k < half; k++) {
                    float wr = COS_TABLE[twiddleIdx];
                    float wi = sign * SIN_TABLE[twiddleIdx];
                    twiddleIdx += step;

                    int u = start + k;
                    int v = u + half;
                    float vr = re[v], vi = im[v];
                    float tr = wr * vr - wi * vi;
                    float ti = wr * vi + wi * vr;
                    re[v] = re[u] - tr;
                    im[v] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                }
            }
        }
        if (inverse) {
            float invN = 1.0f / FFT_SIZE;
            for (int i = 0; i < FFT_SIZE; i++) {
                re[i] *= invN;
                im[i] *= invN;
            }
        }
    }
}
