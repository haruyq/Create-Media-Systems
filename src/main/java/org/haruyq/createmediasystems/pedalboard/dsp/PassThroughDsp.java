package org.haruyq.createmediasystems.pedalboard.dsp;

import org.haruyq.createmediasystems.pedalboard.PedalState;

/** Transparent pass-through (junction box, power supply, riser) or mute-on-engage (tuner). */
public final class PassThroughDsp implements PedalDsp {
    private final boolean mutesWhenEnabled;

    public PassThroughDsp(boolean mutesWhenEnabled) {
        this.mutesWhenEnabled = mutesWhenEnabled;
    }

    @Override
    public void configure(PedalState state) {
    }

    @Override
    public void process(double[] frame) {
        if (mutesWhenEnabled) {
            frame[0] = 0;
            frame[1] = 0;
        }
    }

    @Override
    public boolean mutesWhenEnabled() {
        return mutesWhenEnabled;
    }

    @Override
    public boolean isPassive() {
        return !mutesWhenEnabled;
    }
}
