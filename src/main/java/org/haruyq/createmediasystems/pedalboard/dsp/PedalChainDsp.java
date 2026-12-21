package org.haruyq.createmediasystems.pedalboard.dsp;

import java.util.List;
import org.haruyq.createmediasystems.amp.AmpDsp;
import org.haruyq.createmediasystems.amp.AmpRegistry;
import org.haruyq.createmediasystems.amp.AmpSpec;
import org.haruyq.createmediasystems.amp.AmpState;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.playback.Pcm;

/**
 * Audio-thread signal processor for a resolved guitar/keytar rig chain: stompbox pedals,
 * Neural Amp Modeler (NAM) amplifier preamps, FX-loop post-preamp pedals, power-amp & built-in amp effects,
 * and 48 kHz partitioned-FFT cabinet impulse responses.
 * Smoothly crossfades topology changes and bypass transitions without clicks.
 */
public final class PedalChainDsp {
    private static final int CROSSFADE = Pcm.RATE / 50;
    private static final double WET_SMOOTH = -Math.expm1(-1.0 / (.010 * Pcm.RATE));

    /** One resolved pedal step in the active chain (legacy/convenience record). */
    public record Node(String key, PedalState state, boolean powered) {
    }

    /** Unified ordered stage descriptor in a resolved guitar rig (pedals, amp preamp, amp power, cabinet IR). */
    public sealed interface RigStage permits PedalStageSpec, AmpPreampSpec, AmpPowerSpec, CabinetIrSpec {
        String key();
        String topologyId();
    }

    public record PedalStageSpec(String key, PedalState state, boolean powered) implements RigStage {
        @Override public String topologyId() { return "p:" + state.pedalId(); }
    }

    public record AmpPreampSpec(String key, AmpState state, String inputJack) implements RigStage {
        @Override public String topologyId() { return "ap:" + state.ampId() + ":" + inputJack; }
    }

    public record AmpPowerSpec(String key, AmpState state, String inputJack) implements RigStage {
        @Override public String topologyId() { return "aw:" + state.ampId() + ":" + inputJack; }
    }

    public record CabinetIrSpec(String key, AmpState state) implements RigStage {
        @Override public String topologyId() { return "cab:" + state.ampId(); }
    }

    private List<RigStage> specs = List.of();
    private RuntimeStage[] stages = new RuntimeStage[0];
    private RuntimeStage[] previous;
    private int remaining;
    private final double[] work = new double[2];
    private final double[] oldWork = new double[2];
    private float[] oldLeft = new float[2048];
    private float[] oldRight = new float[2048];
    private final float[] singleL = new float[1];
    private final float[] singleR = new float[1];

    public PedalChainDsp() {
    }

    public PedalChainDsp(List<Node> initial) {
        configure(initial);
        remaining = 0;
        previous = null;
    }

    /** Configures a pedal-only chain (backwards-compatible entry point). */
    public void configure(List<Node> next) {
        List<RigStage> mapped = new java.util.ArrayList<>(next.size());
        for (Node n : next) mapped.add(new PedalStageSpec(n.key(), n.state(), n.powered()));
        configureRig(mapped);
    }

    /** Configures a full unified rig chain (pedals + NAM amp preamp + FX-loop pedals + amp power + cabinet IR). */
    public void configureRig(List<RigStage> next) {
        if (specs.equals(next)) return;
        if (sameTopology(next)) {
            for (int i = 0; i < stages.length; i++) {
                stages[i].configure(next.get(i));
            }
        } else {
            previous = stages;
            stages = createStages(next);
            remaining = CROSSFADE;
        }
        specs = List.copyOf(next);
    }

    private boolean sameTopology(List<RigStage> next) {
        if (specs.size() != next.size()) return false;
        for (int i = 0; i < specs.size(); i++) {
            RigStage a = specs.get(i), b = next.get(i);
            if (!a.key().equals(b.key()) || !a.topologyId().equals(b.topologyId())) return false;
        }
        return true;
    }

    private static RuntimeStage[] createStages(List<RigStage> next) {
        RuntimeStage[] result = new RuntimeStage[next.size()];
        for (int i = 0; i < next.size(); i++) {
            RigStage s = next.get(i);
            if (s instanceof PedalStageSpec p) {
                result[i] = new PedalRuntimeStage(p);
            } else if (s instanceof AmpPreampSpec ap) {
                AmpSpec spec = AmpRegistry.get(ap.state().ampId());
                result[i] = spec != null ? new AmpPreampRuntimeStage(spec, ap) : new NoOpStage();
            } else if (s instanceof AmpPowerSpec aw) {
                AmpSpec spec = AmpRegistry.get(aw.state().ampId());
                result[i] = spec != null ? new AmpPowerRuntimeStage(spec, aw) : new NoOpStage();
            } else if (s instanceof CabinetIrSpec cab) {
                AmpSpec spec = AmpRegistry.get(cab.state().ampId());
                result[i] = spec != null ? new CabinetRuntimeStage(spec, cab) : new NoOpStage();
            } else {
                result[i] = new NoOpStage();
            }
        }
        return result;
    }

    /** High-performance zero-allocation block processor for the complete guitar rig at 48 kHz. */
    public void processBlock(float[] left, float[] right, int frames) {
        if (frames <= 0) return;
        if (remaining == 0) {
            for (RuntimeStage stage : stages) stage.processBlock(left, right, frames);
            return;
        }
        if (oldLeft.length < frames) {
            oldLeft = new float[frames];
            oldRight = new float[frames];
        }
        System.arraycopy(left, 0, oldLeft, 0, frames);
        System.arraycopy(right, 0, oldRight, 0, frames);
        for (RuntimeStage stage : stages) stage.processBlock(left, right, frames);
        for (RuntimeStage stage : previous) stage.processBlock(oldLeft, oldRight, frames);
        for (int i = 0; i < frames; i++) {
            if (remaining > 0) {
                float t = remaining / (float) CROSSFADE;
                left[i] += t * (oldLeft[i] - left[i]);
                right[i] += t * (oldRight[i] - right[i]);
                remaining--;
            }
        }
        if (remaining == 0) previous = null;
    }

    /** Per-sample stereo entry point (preserved for unit tests & single-sample callers). */
    public void process(double[] stereo) {
        if (remaining == 0) {
            for (RuntimeStage stage : stages) stage.processSample(stereo, singleL, singleR);
            return;
        }
        oldWork[0] = stereo[0];
        oldWork[1] = stereo[1];
        for (RuntimeStage stage : stages) stage.processSample(stereo, singleL, singleR);
        for (RuntimeStage stage : previous) stage.processSample(oldWork, singleL, singleR);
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

    private interface RuntimeStage {
        void configure(RigStage spec);
        void processBlock(float[] left, float[] right, int frames);
        default void processSample(double[] stereo, float[] tmpL, float[] tmpR) {
            tmpL[0] = (float) stereo[0];
            tmpR[0] = (float) stereo[1];
            processBlock(tmpL, tmpR, 1);
            stereo[0] = tmpL[0];
            stereo[1] = tmpR[0];
        }
    }

    private static final class NoOpStage implements RuntimeStage {
        @Override public void configure(RigStage spec) {}
        @Override public void processBlock(float[] left, float[] right, int frames) {}
        @Override public void processSample(double[] stereo, float[] tmpL, float[] tmpR) {}
    }

    private static final class PedalRuntimeStage implements RuntimeStage {
        private final PedalDsp dsp;
        private final boolean requiresPower;
        private double wet, wetTarget;
        private double pass, passTarget;
        private final double[] dry = new double[2];
        private final double[] stereo = new double[2];

        PedalRuntimeStage(PedalStageSpec node) {
            PedalSpec spec = PedalRegistry.get(node.state().pedalId());
            this.dsp = spec != null ? spec.createDsp() : new PassThroughDsp(false);
            this.requiresPower = spec != null && spec.requiresPower;
            configure(node);
            wet = wetTarget;
            pass = passTarget;
        }

        @Override
        public void configure(RigStage spec) {
            PedalStageSpec node = (PedalStageSpec) spec;
            boolean powered = !requiresPower || node.powered();
            passTarget = powered ? 1 : 0;
            wetTarget = powered && node.state().enabled() ? 1 : 0;
            dsp.configure(node.state());
        }

        @Override
        public void processBlock(float[] left, float[] right, int frames) {
            for (int i = 0; i < frames; i++) {
                stereo[0] = left[i];
                stereo[1] = right[i];
                processInner(stereo);
                left[i] = (float) stereo[0];
                right[i] = (float) stereo[1];
            }
        }

        @Override
        public void processSample(double[] s, float[] tmpL, float[] tmpR) {
            processInner(s);
        }

        private void processInner(double[] stereo) {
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

    private static final class AmpPreampRuntimeStage implements RuntimeStage {
        private final AmpDsp.PreampStage inner;

        AmpPreampRuntimeStage(AmpSpec spec, AmpPreampSpec node) {
            this.inner = new AmpDsp.PreampStage(spec, node.inputJack(), node.state());
        }

        @Override
        public void configure(RigStage spec) {
            inner.configure(((AmpPreampSpec) spec).state());
        }

        @Override
        public void processBlock(float[] left, float[] right, int frames) {
            inner.processBlock(left, right, frames);
        }
    }

    private static final class AmpPowerRuntimeStage implements RuntimeStage {
        private final AmpDsp.PowerAmpStage inner;

        AmpPowerRuntimeStage(AmpSpec spec, AmpPowerSpec node) {
            this.inner = new AmpDsp.PowerAmpStage(spec, node.inputJack(), node.state());
        }

        @Override
        public void configure(RigStage spec) {
            inner.configure(((AmpPowerSpec) spec).state());
        }

        @Override
        public void processBlock(float[] left, float[] right, int frames) {
            inner.processBlock(left, right, frames);
        }
    }

    private static final class CabinetRuntimeStage implements RuntimeStage {
        private final AmpDsp.CabinetStage inner;

        CabinetRuntimeStage(AmpSpec spec, CabinetIrSpec node) {
            this.inner = new AmpDsp.CabinetStage(spec, node.state());
        }

        @Override
        public void configure(RigStage spec) {
            inner.configure(((CabinetIrSpec) spec).state());
        }

        @Override
        public void processBlock(float[] left, float[] right, int frames) {
            inner.processBlock(left, right, frames);
        }
    }
}
