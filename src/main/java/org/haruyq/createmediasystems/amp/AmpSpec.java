package org.haruyq.createmediasystems.amp;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.JackKind;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.JackSpec;
import org.jetbrains.annotations.Nullable;

/**
 * Declarative hardware specification of a guitar amplifier combo, amplifier head, or speaker cabinet.
 * All coordinates are expressed in 1/16-block model units (0..16), centered around X=8,
 * with the front faceplate / speaker grille toward +Z and rear panel toward -Z.
 */
public final class AmpSpec {
    public enum FormFactor {
        COMBO,
        HEAD,
        CABINET
    }

    public enum ControlKind {
        KNOB,
        TOGGLE_2WAY,
        SWITCH_3WAY,
        ROCKER
    }

    public enum KnobStyle {
        ROLAND_SILVER,
        FENDER_SKIRTED,
        MARSHALL_GOLD,
        MESA_KNURLED,
        EVH_CHICKEN_HEAD
    }

    /** One interactive front-panel knob, toggle, rocker, or 3-way switch in local 0..16 model space. */
    public record ControlSpec(
            int index,
            String name,
            ControlKind kind,
            float x, float y, float z,
            float radius,
            int defaultValue,
            int min, int max,
            IntFunction<String> readout) {
        public int clamp(int v) {
            return Math.clamp(v, min, max);
        }

        public float normalized(int v) {
            return max == min ? 0f : (clamp(v) - min) / (float) (max - min);
        }
    }

    /** One switchable channel (maps to a default built-in .nam capture & front LED color). */
    public record ChannelSpec(int index, String name, String defaultNamId, int ledColor) {
    }

    /** Front-panel pilot jewel or channel indicator LED. */
    public record LampSpec(float x, float y, float z, float radius, int color, boolean isChannelLamp) {
    }

    /** Normalized front control strip region used by AmpControlScreen to frame the close-up front panel. */
    public record PanelViewport(float minX, float maxX, float minY, float maxY, float frontZ) {
        public float centerX() { return (minX + maxX) * 0.5f; }
        public float centerY() { return (minY + maxY) * 0.5f; }
        public float width() { return maxX - minX; }
        public float height() { return maxY - minY; }
    }

    public final ResourceLocation id;
    public final FormFactor formFactor;
    public final float minX, maxX, minY, maxY, minZ, maxZ;
    public final KnobStyle knobStyle;
    public final List<JackSpec> jacks;
    public final List<ControlSpec> controls;
    public final List<ChannelSpec> channels;
    @Nullable public final String defaultIrId;
    public final PanelViewport panelViewport;
    @Nullable public final LampSpec powerLamp;
    @Nullable public final LampSpec channelLamp;
    public final int powerControlIndex;
    public final int standbyControlIndex;
    public final int channelControlIndex;
    private final Map<Direction, VoxelShape> shapes;

    AmpSpec(ResourceLocation id, FormFactor formFactor,
            float minX, float maxX, float minY, float maxY, float minZ, float maxZ,
            KnobStyle knobStyle, List<JackSpec> jacks, List<ControlSpec> controls,
            List<ChannelSpec> channels, @Nullable String defaultIrId,
            PanelViewport panelViewport, @Nullable LampSpec powerLamp, @Nullable LampSpec channelLamp,
            int powerControlIndex, int standbyControlIndex, int channelControlIndex) {
        this.id = id;
        this.formFactor = formFactor;
        this.minX = minX;
        this.maxX = maxX;
        this.minY = minY;
        this.maxY = maxY;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.knobStyle = knobStyle;
        this.jacks = List.copyOf(jacks);
        this.controls = List.copyOf(controls);
        this.channels = List.copyOf(channels);
        this.defaultIrId = defaultIrId;
        this.panelViewport = panelViewport;
        this.powerLamp = powerLamp;
        this.channelLamp = channelLamp;
        this.powerControlIndex = powerControlIndex;
        this.standbyControlIndex = standbyControlIndex;
        this.channelControlIndex = channelControlIndex;
        this.shapes = buildShapes();
    }

    public boolean isAmplifier() {
        return formFactor == FormFactor.COMBO || formFactor == FormFactor.HEAD;
    }

    public boolean hasBuiltInSpeaker() {
        return formFactor == FormFactor.COMBO || formFactor == FormFactor.CABINET;
    }

    public Component displayName() {
        return Component.translatable("block." + id.getNamespace() + "." + id.getPath());
    }

    public Component controlLabel(ControlSpec control) {
        return Component.translatable("amp." + id.getNamespace() + "." + id.getPath() + ".control." + control.name());
    }

    public int[] defaultValues() {
        int[] vals = new int[controls.size()];
        for (int i = 0; i < controls.size(); i++) {
            vals[i] = controls.get(i).defaultValue();
        }
        return vals;
    }

    public AmpState defaultState() {
        return new AmpState(id, defaultValues(), "", "", false);
    }

    @Nullable
    public JackSpec jack(String name) {
        for (JackSpec j : jacks) {
            if (j.name().equals(name)) return j;
        }
        return null;
    }

    @Nullable
    public JackSpec primaryInputJack() {
        for (JackSpec j : jacks) {
            if (j.kind() == JackKind.AUDIO_IN && !j.name().equals("fx_return")) return j;
        }
        return null;
    }

    public int controlIndex(String name) {
        for (ControlSpec c : controls) {
            if (c.name().equals(name)) return c.index();
        }
        return -1;
    }

    public boolean isPowered(AmpState state) {
        if (formFactor == FormFactor.CABINET) return true;
        return powerControlIndex < 0 || state.value(powerControlIndex) != 0;
    }

    public boolean isPlayReady(AmpState state) {
        if (!isPowered(state)) return false;
        return standbyControlIndex < 0 || state.value(standbyControlIndex) != 0;
    }

    public int activeChannelIndex(AmpState state) {
        if (channels.isEmpty()) return 0;
        if (channelControlIndex < 0) return 0;
        return Math.clamp(state.value(channelControlIndex), 0, channels.size() - 1);
    }

    @Nullable
    public ChannelSpec activeChannel(AmpState state) {
        if (channels.isEmpty()) return null;
        return channels.get(activeChannelIndex(state));
    }

    public String resolvedNamId(AmpState state) {
        if (!state.customNam().isEmpty()) return state.customNam();
        ChannelSpec ch = activeChannel(state);
        return ch != null ? ch.defaultNamId() : "";
    }

    public String resolvedIrId(AmpState state) {
        if (!state.customIr().isEmpty()) return state.customIr();
        return defaultIrId != null ? defaultIrId : "";
    }

    public VoxelShape shape(Direction facing) {
        return shapes.getOrDefault(facing, shapes.get(Direction.SOUTH));
    }

    /** World-space center of the speaker grille mouth for spatial OpenAL audio emission. */
    public Vec3 speakerMouth(BlockPos pos, Direction front) {
        double cx = (minX + maxX) * 0.5;
        double cy = formFactor == FormFactor.COMBO ? (minY + maxY) * 0.44 : (minY + maxY) * 0.50;
        return worldPoint(pos, front, new Vec3(cx, cy, maxZ + 0.25));
    }

    public static Vec3 worldPoint(BlockPos pos, Direction front, Vec3 localModel16) {
        Direction right = front.getCounterClockWise();
        double dx = (localModel16.x - 8.0) / 16.0;
        double dy = localModel16.y / 16.0;
        double dz = (localModel16.z - 8.0) / 16.0;
        return new Vec3(
                pos.getX() + 0.5 + dx * right.getStepX() + dz * front.getStepX(),
                pos.getY() + dy,
                pos.getZ() + 0.5 + dx * right.getStepZ() + dz * front.getStepZ());
    }

    public static Vec3 worldDir(Direction front, Vec3 localDir) {
        Direction right = front.getCounterClockWise();
        return new Vec3(
                localDir.x * right.getStepX() + localDir.z * front.getStepX(),
                localDir.y,
                localDir.x * right.getStepZ() + localDir.z * front.getStepZ());
    }

    private Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction front : Direction.Plane.HORIZONTAL) {
            Direction right = front.getCounterClockWise();
            double xa = 8 + (minX - 8) * right.getStepX() + (minZ - 8) * front.getStepX();
            double xb = 8 + (maxX - 8) * right.getStepX() + (maxZ - 8) * front.getStepX();
            double za = 8 + (minX - 8) * right.getStepZ() + (minZ - 8) * front.getStepZ();
            double zb = 8 + (maxX - 8) * right.getStepZ() + (maxZ - 8) * front.getStepZ();
            map.put(front, Block.box(
                    Math.max(0, Math.min(xa, xb)), Math.max(0, minY), Math.max(0, Math.min(za, zb)),
                    Math.min(16, Math.max(xa, xb)), Math.min(16, maxY), Math.min(16, Math.max(za, zb))));
        }
        return map;
    }

    public static String formatTen(int v) {
        return String.format(Locale.ROOT, "%.1f", v / 10.0);
    }

    public static Builder builder(ResourceLocation id, FormFactor formFactor) {
        return new Builder(id, formFactor);
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final FormFactor formFactor;
        private float minX = 0.4f, maxX = 15.6f, minY = 0f, maxY = 16f, minZ = 4.0f, maxZ = 12.0f;
        private KnobStyle knobStyle = KnobStyle.MARSHALL_GOLD;
        private final java.util.ArrayList<JackSpec> jacks = new java.util.ArrayList<>();
        private final java.util.ArrayList<ControlSpec> controls = new java.util.ArrayList<>();
        private final java.util.ArrayList<ChannelSpec> channels = new java.util.ArrayList<>();
        @Nullable private String defaultIrId;
        private PanelViewport panelViewport = new PanelViewport(0.6f, 15.4f, 0.8f, 3.6f, 12.0f);
        @Nullable private LampSpec powerLamp;
        @Nullable private LampSpec channelLamp;
        private int powerControlIndex = -1;
        private int standbyControlIndex = -1;
        private int channelControlIndex = -1;

        private Builder(ResourceLocation id, FormFactor formFactor) {
            this.id = id;
            this.formFactor = formFactor;
        }

        public Builder bounds(float minX, float maxX, float minY, float maxY, float minZ, float maxZ) {
            this.minX = minX; this.maxX = maxX;
            this.minY = minY; this.maxY = maxY;
            this.minZ = minZ; this.maxZ = maxZ;
            return this;
        }

        public Builder knobStyle(KnobStyle style) {
            this.knobStyle = style;
            return this;
        }

        public Builder panelViewport(float minX, float maxX, float minY, float maxY, float frontZ) {
            this.panelViewport = new PanelViewport(minX, maxX, minY, maxY, frontZ);
            return this;
        }

        public Builder defaultIr(@Nullable String irId) {
            this.defaultIrId = irId;
            return this;
        }

        public Builder jack(String name, JackKind kind, float x, float y, float z,
                            float dirX, float dirY, float dirZ, float clearance) {
            jacks.add(new JackSpec(name, kind, x, y, z, dirX, dirY, dirZ, clearance));
            return this;
        }

        public Builder channel(String name, String defaultNamId, int ledColor) {
            channels.add(new ChannelSpec(channels.size(), name, defaultNamId, ledColor));
            return this;
        }

        public Builder knob(String name, float x, float y, float z, float radius, int def) {
            controls.add(new ControlSpec(controls.size(), name, ControlKind.KNOB, x, y, z, radius,
                    def, 0, 100, AmpSpec::formatTen));
            return this;
        }

        public Builder toggle(String name, float x, float y, float z, float radius, int def, IntFunction<String> readout) {
            int idx = controls.size();
            controls.add(new ControlSpec(idx, name, ControlKind.TOGGLE_2WAY, x, y, z, radius, def, 0, 1, readout));
            if (name.equals("power")) powerControlIndex = idx;
            if (name.equals("standby")) standbyControlIndex = idx;
            return this;
        }

        public Builder rocker(String name, float x, float y, float z, float radius, int def, IntFunction<String> readout) {
            int idx = controls.size();
            controls.add(new ControlSpec(idx, name, ControlKind.ROCKER, x, y, z, radius, def, 0, 1, readout));
            if (name.equals("power")) powerControlIndex = idx;
            if (name.equals("standby")) standbyControlIndex = idx;
            return this;
        }

        public Builder switch3(String name, float x, float y, float z, float radius, int def, IntFunction<String> readout) {
            int idx = controls.size();
            controls.add(new ControlSpec(idx, name, ControlKind.SWITCH_3WAY, x, y, z, radius, def, 0, 2, readout));
            if (name.equals("channel")) channelControlIndex = idx;
            return this;
        }

        public Builder powerLamp(float x, float y, float z, float radius, int color) {
            this.powerLamp = new LampSpec(x, y, z, radius, color, false);
            return this;
        }

        public Builder channelLamp(float x, float y, float z, float radius, int defaultColor) {
            this.channelLamp = new LampSpec(x, y, z, radius, defaultColor, true);
            return this;
        }

        public AmpSpec build() {
            return new AmpSpec(id, formFactor, minX, maxX, minY, maxY, minZ, maxZ, knobStyle,
                    jacks, controls, channels, defaultIrId, panelViewport, powerLamp, channelLamp,
                    powerControlIndex, standbyControlIndex, channelControlIndex);
        }
    }
}
