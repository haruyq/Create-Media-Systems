package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.haruyq.mediasystems.pedalboard.dsp.PedalDsp;
import org.jetbrains.annotations.Nullable;

/**
 * Declarative specification of a pedal or board-mountable utility unit.
 * All coordinates are expressed in 1/16-block model units at 1.0x floor scale, centered around (8, 0, 8)
 * with the footswitch/front edge toward +Z and top/knobs toward -Z.
 * Mounting on a pedalboard scales the exact same coordinates by {@link #BOARD_SCALE}.
 */
public final class PedalSpec {
    /** Scale factor applied when a pedal is mounted onto a pedalboard (BOSS compact ≈ 3.7 × 7.0 px). */
    public static final float BOARD_SCALE = 0.48f;

    public enum Category {
        EFFECT, UTILITY, POWER_SUPPLY, RISER
    }

    public enum JackKind {
        AUDIO_IN, AUDIO_OUT, DC_IN, DC_OUT, SPEAKER_IN, SPEAKER_OUT;

        public boolean isAudio() {
            return this == AUDIO_IN || this == AUDIO_OUT;
        }

        public boolean isDc() {
            return this == DC_IN || this == DC_OUT;
        }

        public boolean isSpeaker() {
            return this == SPEAKER_IN || this == SPEAKER_OUT;
        }

        public boolean compatibleWith(JackKind other) {
            return (this == AUDIO_OUT && other == AUDIO_IN)
                    || (this == AUDIO_IN && other == AUDIO_OUT)
                    || (this == DC_OUT && other == DC_IN)
                    || (this == DC_IN && other == DC_OUT)
                    || (this == SPEAKER_OUT && other == SPEAKER_IN)
                    || (this == SPEAKER_IN && other == SPEAKER_OUT);
        }
    }

    public enum ControlKind {
        KNOB_FULL, KNOB_OUTER, KNOB_INNER, SLIDER, TOGGLE, STEPPED
    }

    public enum EnclosureStyle {
        METAL_ZONE_OBJ,
        BOSS_COMPACT,
        BOUTIQUE_STOMP,
        TUNER,
        POWER_SUPPLY,
        JUNCTION_BOX,
        RISER
    }

    /**
     * One physical jack on a pedal in 1.0x local model units (0..16).
     * {@code clearance} is how far the plugged connector protrudes along {@code (dirX, dirY, dirZ)}.
     */
    public record JackSpec(String name, JackKind kind, float x, float y, float z,
                           float dirX, float dirY, float dirZ, float clearance) {
        public Vec3 position() {
            return new Vec3(x, y, z);
        }

        public Vec3 direction() {
            return new Vec3(dirX, dirY, dirZ);
        }

        public Component label() {
            return Component.translatable("pedalboard.media_systems.jack." + name.toLowerCase(Locale.ROOT));
        }
    }

    /** One interactive knob/pot/switch on a pedal in 1.0x local model units. */
    public record ControlSpec(int index, String name, ControlKind kind,
                              float x, float baseY, float topY, float z, float radius,
                              int defaultValue, int min, int max, int outerPartner,
                              IntFunction<String> readout) {
        public int clamp(int value) {
            return MsMath.clamp(value, min, max);
        }

        public float normalized(int value) {
            return max == min ? 0f : (clamp(value) - min) / (float) (max - min);
        }
    }

    /** Footswitch or stomp treadle area (in 1.0x local model units). */
    public record FootSwitchSpec(float minX, float maxX, float minZ, float maxZ,
                                 float topY, float pivotY, float pivotZ, float pressDegrees) {
    }

    /** Status LED position and color (0xRRGGBB). */
    public record LedSpec(float x, float y, float z, float radius, int color) {
    }

    /** Visual appearance parameters for procedural rendering or standalone OBJ parts. */
    public record VisualSpec(EnclosureStyle style, int caseColor, int faceColor, int accentColor, int knobColor) {
    }

    /** Internal passive routing pair (used by Junction Box's independent channels). */
    public record InternalRoute(String inJack, String outJack) {
    }

    public final ResourceLocation id;
    public final Category category;
    /** Footprint dimensions at 1.0x floor scale (in 1/16-block model units). */
    public final float width, depth, height;
    /** Local bounds in 1.0x space: [minX..maxX] × [0..height] × [minZ..maxZ]. */
    public final float minX, maxX, minZ, maxZ;
    public final boolean underMountable;
    public final boolean requiresPower;
    public final boolean isRiser;
    public final List<JackSpec> jacks;
    public final List<ControlSpec> controls;
    @Nullable
    public final FootSwitchSpec footSwitch;
    @Nullable
    public final LedSpec led;
    public final VisualSpec visuals;
    public final List<InternalRoute> internalRoutes;
    public final Supplier<PedalDsp> dspFactory;
    private final Map<Direction, VoxelShape> floorShapes;

    PedalSpec(ResourceLocation id, Category category,
              float minX, float maxX, float minZ, float maxZ, float height,
              boolean underMountable, boolean requiresPower, boolean isRiser,
              List<JackSpec> jacks, List<ControlSpec> controls,
              @Nullable FootSwitchSpec footSwitch, @Nullable LedSpec led,
              VisualSpec visuals, List<InternalRoute> internalRoutes,
              Supplier<PedalDsp> dspFactory) {
        this.id = id;
        this.category = category;
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.width = maxX - minX;
        this.depth = maxZ - minZ;
        this.height = height;
        this.underMountable = underMountable;
        this.requiresPower = requiresPower;
        this.isRiser = isRiser;
        this.jacks = List.copyOf(jacks);
        this.controls = List.copyOf(controls);
        this.footSwitch = footSwitch;
        this.led = led;
        this.visuals = visuals;
        this.internalRoutes = List.copyOf(internalRoutes);
        this.dspFactory = dspFactory;
        this.floorShapes = buildFloorShapes();
    }

    public Component displayName() {
        return Component.translatable("block." + id.getNamespace() + "." + id.getPath());
    }

    public Component controlLabel(ControlSpec control) {
        return Component.translatable("pedal." + id.getNamespace() + "." + id.getPath() + ".control." + control.name());
    }

    public int[] defaultValues() {
        int[] values = new int[controls.size()];
        for (int i = 0; i < controls.size(); i++) {
            values[i] = controls.get(i).defaultValue();
        }
        return values;
    }

    public PedalState defaultState() {
        return new PedalState(id, category != Category.UTILITY || !dspFactory.get().mutesWhenEnabled(), defaultValues());
    }

    public PedalDsp createDsp() {
        return dspFactory.get();
    }

    @Nullable
    public JackSpec jack(String name) {
        for (JackSpec jack : jacks) {
            if (jack.name().equals(name)) return jack;
        }
        return null;
    }

    @Nullable
    public JackSpec firstJack(JackKind kind) {
        for (JackSpec jack : jacks) {
            if (jack.kind() == kind) return jack;
        }
        return null;
    }

    /** Finds the control hit by {@code local} (1.0x model units), favoring inner caps on concentric pots. */
    @Nullable
    public ControlSpec controlAt(Vec3 local) {
        ControlSpec hit = null;
        for (ControlSpec c : controls) {
            if (c.kind() == ControlKind.SLIDER) {
                if (local.y >= c.baseY() - .15 && local.y <= c.topY() + .30
                        && Math.abs(local.x - c.x()) <= .38
                        && Math.abs(local.z - c.z()) <= 1.25) {
                    hit = c;
                }
            } else if (local.y >= c.baseY() - .15 && local.y <= c.topY() + .20
                    && Math.abs(local.x - c.x()) <= c.radius() + .15
                    && Math.abs(local.z - c.z()) <= c.radius() + .15) {
                hit = c;
            }
        }
        return hit;
    }

    /** Finds the closest jack within {@code tolerance} (in 1.0x model units) of {@code local}. */
    @Nullable
    public JackSpec jackAt(Vec3 local, double tolerance) {
        JackSpec nearest = null;
        double bestDistSq = tolerance * tolerance;
        for (JackSpec jack : jacks) {
            // Check both the jack socket and slightly outward along its plug direction.
            Vec3 p = jack.position();
            double dSq = p.distanceToSqr(local);
            Vec3 tip = p.add(jack.direction().scale(jack.clearance() * .45));
            dSq = Math.min(dSq, tip.distanceToSqr(local));
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                nearest = jack;
            }
        }
        return nearest;
    }

    public boolean hasFootSwitch() {
        return footSwitch != null;
    }

    public VoxelShape floorShape(Direction facing) {
        return floorShapes.getOrDefault(facing, floorShapes.get(Direction.SOUTH));
    }

    private Map<Direction, VoxelShape> buildFloorShapes() {
        var map = new EnumMap<Direction, VoxelShape>(Direction.class);
        for (Direction front : Direction.Plane.HORIZONTAL) {
            VoxelShape shape = orientedBox(front, minX, 0, minZ, maxX, height, maxZ);
            for (ControlSpec c : controls) {
                double zHalf = c.kind() == ControlKind.SLIDER ? 1.25 : c.radius();
                shape = Shapes.or(shape, orientedBox(front,
                        c.x() - c.radius(), c.baseY(), c.z() - zHalf,
                        c.x() + c.radius(), c.topY(), c.z() + zHalf));
            }
            for (JackSpec j : jacks) {
                shape = Shapes.or(shape, orientedBox(front,
                        j.x() - .45, Math.max(0, j.y() - .45), j.z() - .45,
                        j.x() + .45, j.y() + .45, j.z() + .45));
            }
            map.put(front, shape);
        }
        return map;
    }

    private static VoxelShape orientedBox(Direction front, double x0, double y0, double z0, double x1, double y1, double z1) {
        Direction right = front.getCounterClockWise();
        double xa = 8 + (x0 - 8) * right.getStepX() + (z0 - 8) * front.getStepX();
        double xb = 8 + (x1 - 8) * right.getStepX() + (z1 - 8) * front.getStepX();
        double za = 8 + (x0 - 8) * right.getStepZ() + (z0 - 8) * front.getStepZ();
        double zb = 8 + (x1 - 8) * right.getStepZ() + (z1 - 8) * front.getStepZ();
        return net.minecraft.world.level.block.Block.box(
                Math.min(xa, xb), y0, Math.min(za, zb), Math.max(xa, xb), y1, Math.max(za, zb));
    }

    /** Converts a world-space point inside a 1.0x floor pedal block to 1.0x local model coordinates (0..16). */
    public static Vec3 floorModelPoint(net.minecraft.core.BlockPos pos, Direction front, Vec3 worldPoint) {
        Direction right = front.getCounterClockWise();
        Vec3 offset = worldPoint.subtract(Vec3.atCenterOf(pos)).scale(16);
        return new Vec3(
                8 + offset.x * right.getStepX() + offset.z * right.getStepZ(),
                8 + offset.y,
                8 + offset.x * front.getStepX() + offset.z * front.getStepZ());
    }

    /** Converts a 1.0x local model coordinate (0..16) to world-space coordinates for a floor pedal block. */
    public static Vec3 floorWorldPoint(net.minecraft.core.BlockPos pos, Direction front, Vec3 localModel16) {
        Direction right = front.getCounterClockWise();
        double dx = (localModel16.x - 8) / 16.0;
        double dy = localModel16.y / 16.0;
        double dz = (localModel16.z - 8) / 16.0;
        return new Vec3(
                pos.getX() + 0.5 + dx * right.getStepX() + dz * front.getStepX(),
                pos.getY() + dy,
                pos.getZ() + 0.5 + dx * right.getStepZ() + dz * front.getStepZ());
    }

    /** Converts a 1.0x local direction vector to world-space direction for a floor pedal block. */
    public static Vec3 floorWorldDir(Direction front, Vec3 localDir) {
        Direction right = front.getCounterClockWise();
        return new Vec3(
                localDir.x * right.getStepX() + localDir.z * front.getStepX(),
                localDir.y,
                localDir.x * right.getStepZ() + localDir.z * front.getStepZ());
    }

    /** Center X of the enclosure in 1.0x model space. */
    public float centerX() {
        return (minX + maxX) * 0.5f;
    }

    /** Center Z of the enclosure in 1.0x model space. */
    public float centerZ() {
        return (minZ + maxZ) * 0.5f;
    }

    public static Builder builder(ResourceLocation id, Category category) {
        return new Builder(id, category);
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final Category category;
        private float minX = 4.1f, maxX = 11.9f, minZ = 0.6f, maxZ = 15.2f, height = 4.0f;
        private boolean underMountable;
        private boolean requiresPower = true;
        private boolean isRiser;
        private final java.util.ArrayList<JackSpec> jacks = new java.util.ArrayList<>();
        private final java.util.ArrayList<ControlSpec> controls = new java.util.ArrayList<>();
        @Nullable
        private FootSwitchSpec footSwitch;
        @Nullable
        private LedSpec led;
        private VisualSpec visuals = new VisualSpec(EnclosureStyle.BOSS_COMPACT, 0x24262A, 0x1A1B1F, 0xD0D0CC, 0x1A1A1D);
        private final java.util.ArrayList<InternalRoute> internalRoutes = new java.util.ArrayList<>();
        private Supplier<PedalDsp> dspFactory = () -> new org.haruyq.mediasystems.pedalboard.dsp.PassThroughDsp(false);

        private Builder(ResourceLocation id, Category category) {
            this.id = id;
            this.category = category;
        }

        public Builder bounds(float minX, float maxX, float minZ, float maxZ, float height) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.height = height;
            return this;
        }

        public Builder underMountable(boolean value) {
            this.underMountable = value;
            return this;
        }

        public Builder requiresPower(boolean value) {
            this.requiresPower = value;
            return this;
        }

        public Builder riser(boolean value) {
            this.isRiser = value;
            return this;
        }

        public Builder jack(String name, JackKind kind, float x, float y, float z,
                            float dirX, float dirY, float dirZ, float clearance) {
            jacks.add(new JackSpec(name, kind, x, y, z, dirX, dirY, dirZ, clearance));
            return this;
        }

        public Builder standardBossJacks() {
            // Exact alignment with BOSS-compact OBJ chrome jack nuts & rear 9V DC barrel socket.
            jack("in", JackKind.AUDIO_IN, 12.10f, 2.39f, 5.81f, 1, 0, 0, 2.1f);
            jack("out", JackKind.AUDIO_OUT, 3.90f, 2.39f, 5.81f, -1, 0, 0, 2.1f);
            jack("dc", JackKind.DC_IN, 8.00f, 2.84f, 0.53f, 0, 0, -1, 1.4f);
            return this;
        }

        public Builder standardBoutiqueJacks() {
            // Side IN/OUT + top DC.
            jack("in", JackKind.AUDIO_IN, maxX + 0.15f, 1.6f, 5.8f, 1, 0, 0, 2.1f);
            jack("out", JackKind.AUDIO_OUT, minX - 0.15f, 1.6f, 5.8f, -1, 0, 0, 2.1f);
            jack("dc", JackKind.DC_IN, 8.0f, 1.8f, minZ - 0.1f, 0, 0, -1, 1.4f);
            return this;
        }

        public Builder knob(String name, ControlKind kind, float x, float baseY, float topY, float z, float radius,
                            int defaultValue, int min, int max, int outerPartner, IntFunction<String> readout) {
            controls.add(new ControlSpec(controls.size(), name, kind, x, baseY, topY, z, radius,
                    defaultValue, min, max, outerPartner, readout));
            return this;
        }

        public Builder knob(String name, float x, float baseY, float topY, float z, float radius,
                            int defaultValue, IntFunction<String> readout) {
            int idx = controls.size();
            controls.add(new ControlSpec(idx, name, ControlKind.KNOB_FULL, x, baseY, topY, z, radius,
                    defaultValue, 0, 100, idx, readout));
            return this;
        }

        public Builder slider(String name, float x, float baseY, float topY, float z,
                              int defaultValue, IntFunction<String> readout) {
            int idx = controls.size();
            controls.add(new ControlSpec(idx, name, ControlKind.SLIDER, x, baseY, topY, z, 0.34f,
                    defaultValue, 0, 100, idx, readout));
            return this;
        }

        public Builder footSwitch(float minX, float maxX, float minZ, float maxZ,
                                  float topY, float pivotY, float pivotZ, float pressDegrees) {
            this.footSwitch = new FootSwitchSpec(minX, maxX, minZ, maxZ, topY, pivotY, pivotZ, pressDegrees);
            return this;
        }

        public Builder bossFootSwitch() {
            return footSwitch(4.2f, 11.8f, 9.2f, 14.8f, 4.1f, 3.58f, 5.48f, 2.75f);
        }

        public Builder stompButtonSwitch(float topY, float z) {
            return footSwitch(6.5f, 9.5f, z - 1.5f, z + 1.5f, topY, topY, z, 0f);
        }

        public Builder led(float x, float y, float z, float radius, int color) {
            this.led = new LedSpec(x, y, z, radius, color);
            return this;
        }

        public Builder visuals(EnclosureStyle style, int caseColor, int faceColor, int accentColor, int knobColor) {
            this.visuals = new VisualSpec(style, caseColor, faceColor, accentColor, knobColor);
            return this;
        }

        public Builder internalRoute(String inJack, String outJack) {
            this.internalRoutes.add(new InternalRoute(inJack, outJack));
            return this;
        }

        public Builder dsp(Supplier<PedalDsp> factory) {
            this.dspFactory = factory;
            return this;
        }

        public PedalSpec build() {
            return new PedalSpec(id, category, minX, maxX, minZ, maxZ, height,
                    underMountable, requiresPower, isRiser,
                    jacks, controls, footSwitch, led, visuals, internalRoutes, dspFactory);
        }
    }
}
