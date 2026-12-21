package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;

/**
 * Stereo-capable audio DSP instance for a single mounted or floor-placed pedal.
 * Instances live on the audio thread and are configured from immutable {@link PedalState} snapshots.
 */
public interface PedalDsp {
    /** Updates target parameters from the latest synced pedal state. */
    void configure(PedalState state);

    /**
     * Processes one stereo sample frame in-place: {@code frame[0]} is left, {@code frame[1]} is right.
     * Always called even during bypass transitions so delay lines and envelopes stay warm.
     */
    void process(double[] frame);

    /** True for utility pedals (such as a chromatic tuner) that silence output when engaged. */
    default boolean mutesWhenEnabled() {
        return false;
    }

    /** True for passive routing hardware (junction box, riser, power supply) with zero coloration. */
    default boolean isPassive() {
        return false;
    }
}
