package org.haruyq.mediasystems.amp.nam;

import org.haruyq.mediasystems.platform.MsMath;

/**
 * Immutable parsed Neural Amp Modeler (.nam) model template.
 * Audio threads instantiate lightweight stateful {@link Instance}s via {@link #createInstance(int)}
 * with zero allocations during real-time {@link Instance#process(float[], float[], int)}.
 */
public interface NamModel {
    /** Metadata fields extracted from the .nam JSON header. */
    record Metadata(
            String architecture,
            String version,
            double expectedSampleRate,
            boolean hasLoudness,
            double loudnessDb,
            boolean hasInputLevel,
            double inputLevelDbu,
            boolean hasOutputLevel,
            double outputLevelDbu) {
        public static final double UNKNOWN_SAMPLE_RATE = -1.0;

        /** Gain multiplier normalizing model loudness to -18 dB reference (standard NAM loudness calibration). */
        public float loudnessNormalizationGain() {
            if (!hasLoudness || !Double.isFinite(loudnessDb)) return 1.0f;
            // Standard NAM target loudness is -18 dB LUFS/RMS; clamp to a safe range so broken metadata can't explode.
            double db = MsMath.clamp(-18.0 - loudnessDb, -24.0, 24.0);
            return (float) Math.pow(10.0, db / 20.0);
        }
    }

    Metadata metadata();

    int inputChannels();

    int outputChannels();

    int prewarmSamples();

    /** Creates an independent stateful runtime instance pre-sized for blocks up to {@code maxFrames}. */
    Instance createInstance(int maxFrames);

    /** Mutable audio-thread runtime state for a {@link NamModel}. */
    interface Instance {
        NamModel model();

        /** Resets history buffers and settles initial state via prewarming with silence. */
        void reset();

        /** Processes mono block {@code in[0..frames)} into {@code out[0..frames)} with zero heap allocations. */
        void process(float[] in, float[] out, int frames);

        /** Multi-channel processing entry point ({@code in[ch][frame]} -> {@code out[ch][frame]}). */
        void processMulti(float[][] in, float[][] out, int frames);
    }
}
