package org.haruyq.createmediasystems.pedalboard.dsp;

import java.util.List;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Audio-thread signal processor for a resolved chain of pedals (each identified by a stable key).
 * Smoothly crossfades topology changes and bypass transitions without clicks.
 */
public final class PedalChainDsp {
    private static final int CROSSFADE = Pcm.RATE / 50;
    private static final double WET_SMOOTH = -Math.expm1(-1.0 / (.010 * Pcm.RATE));

    /** One resolved pedal step in the active chain. */
    public record Node(String key, PedalState state, boolean powered) {
    }

    private List<Node> nodes = List.of();
    private Stage[] stages = new Stage[0];
    private Stage[] previous;
    private int remaining;
    private final double[] work = new double[2];
    private final double[] oldWork = new double[2];

    public PedalChainDsp() {
    }

    public PedalChainDsp(List<Node> initial) {
        nodes = List.copyOf(initial);
        stages = createStages(nodes);
    }

    public void configure(List<Node> next) {
        if (nodes.equals(next)) return;
        if (sameTopology(next)) {
            for (int i = 0; i < stages.length; i++) {
                stages[i].configure(next.get(i));
            }
        } else {
            previous = stages;
            stages = createStages(next);
            remaining = CROSSFADE;
        }
        nodes = List.copyOf(next);
    }

    private boolean sameTopology(List<Node> next) {
        if (nodes.size() != next.size()) return false;
        for (int i = 0; i < nodes.size(); i++) {
            Node a = nodes.get(i), b = next.get(i);
            if (!a.key().equals(b.key()) || !a.state().pedalId().equals(b.state().pedalId())) return false;
        }
        return true;
    }

    private static Stage[] createStages(List<Node> nodes) {
        Stage[] result = new Stage[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            result[i] = new Stage(nodes.get(i));
        }
        return result;
    }

    public void process(double[] stereo) {
        if (remaining == 0) {
            for (Stage stage : stages) stage.process(stereo);
            return;
        }
        oldWork[0] = stereo[0];
        oldWork[1] = stereo[1];
        for (Stage stage : stages) stage.process(stereo);
        for (Stage stage : previous) stage.process(oldWork);
        double t = remaining / (double) CROSSFADE;
        stereo[0] += t * (oldWork[0] - stereo[0]);
        stereo[1] += t * (oldWork[1] - stereo[1]);
        if (--remaining == 0) previous = null;
    }

    /** Convenience mono entry point (returns averaged L/R). */
    public double nextMono(double input) {
        work[0] = input;
        work[1] = input;
        process(work);
        return (work[0] + work[1]) * .5;
    }

    private static final class Stage {
        private final PedalDsp dsp;
        private final boolean requiresPower;
        private double wet, wetTarget;
        private double pass, passTarget;
        private final double[] dry = new double[2];

        Stage(Node node) {
            PedalSpec spec = PedalRegistry.get(node.state().pedalId());
            this.dsp = spec != null ? spec.createDsp() : new PassThroughDsp(false);
            this.requiresPower = spec != null && spec.requiresPower;
            configure(node);
            wet = wetTarget;
            pass = passTarget;
        }

        void configure(Node node) {
            boolean powered = !requiresPower || node.powered();
            passTarget = powered ? 1 : 0;
            wetTarget = powered && node.state().enabled() ? 1 : 0;
            dsp.configure(node.state());
        }

        void process(double[] stereo) {
            wet += (wetTarget - wet) * WET_SMOOTH;
            pass += (passTarget - pass) * WET_SMOOTH;
            if (pass < .0001) {
                stereo[0] = 0;
                stereo[1] = 0;
                return;
            }
            if (dsp.isPassive()) {
                stereo[0] *= pass;
                stereo[1] *= pass;
                return;
            }
            dry[0] = stereo[0];
            dry[1] = stereo[1];
            dsp.process(stereo);
            if (wet < .0001) {
                stereo[0] = dry[0] * pass;
                stereo[1] = dry[1] * pass;
            } else {
                stereo[0] = (dry[0] + wet * (stereo[0] - dry[0])) * pass;
                stereo[1] = (dry[1] + wet * (stereo[1] - dry[1])) * pass;
            }
        }
    }
}
