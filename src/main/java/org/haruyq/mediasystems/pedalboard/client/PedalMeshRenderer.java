package org.haruyq.mediasystems.pedalboard.client;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.mesh.Mesh;
import org.haruyq.mediasystems.pedalboard.BoardGeometry;
import org.haruyq.mediasystems.pedalboard.BoardSize;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.jetbrains.annotations.Nullable;

/**
 * High-detail 3D renderer for all pedal enclosure styles (BOSS OBJ/compact, Tuner with live meter,
 * Power Supply, Junction Box, Riser), pedalboard frames (slatted & hardcase finishes), and translucent ghost previews.
 */
public final class PedalMeshRenderer {
    static final float UNIT = 1f / 16f;

    // Existing pixel-exact BOSS MT-2 standalone OBJ model parts
    private static final ModelResourceLocation MT2_BODY = mt2Part("body");
    private static final ModelResourceLocation MT2_TREAD = mt2Part("tread");
    private static final ModelResourceLocation MT2_FULL = mt2Part("knob_full");
    private static final ModelResourceLocation MT2_OUTER = mt2Part("knob_outer");
    private static final ModelResourceLocation MT2_INNER = mt2Part("knob_inner");
    private static final ModelResourceLocation MT2_CHECK_ON = mt2Part("check_on");
    private static final ModelResourceLocation MT2_CHECK_OFF = mt2Part("check_off");
    public static final List<ModelResourceLocation> MT2_PARTS = List.of(
            MT2_BODY, MT2_TREAD, MT2_FULL, MT2_OUTER, MT2_INNER, MT2_CHECK_ON, MT2_CHECK_OFF);

    // High-detail OBJ parts for the 3 real-world-inspired Isolated Power Supplies (Small / Medium / Large)
    private record PsuObjParts(ModelResourceLocation body, ModelResourceLocation leds) {
    }

    private static final PsuObjParts PSU_OJ5 = psuParts("oj_5");
    private static final PsuObjParts PSU_VA08 = psuParts("va_08");
    private static final PsuObjParts PSU_PP12 = psuParts("pp_12");
    private static final Map<ResourceLocation, PsuObjParts> PSU_BY_ID = Map.of(
            PedalRegistry.POWER_SUPPLY_SMALL_ID, PSU_OJ5,
            PedalRegistry.POWER_SUPPLY_ID, PSU_VA08,
            PedalRegistry.POWER_SUPPLY_LARGE_ID, PSU_PP12);
    public static final List<ModelResourceLocation> PSU_PARTS = List.of(
            PSU_OJ5.body, PSU_OJ5.leds, PSU_VA08.body, PSU_VA08.leds, PSU_PP12.body, PSU_PP12.leds);

    // High-detail OBJ parts for all 11 compact pedals (10 BOSS-compact + bespoke Ibanez TS-9 with smaller center TONE knob)
    private record CompactObjParts(ModelResourceLocation body, ModelResourceLocation tread,
                                   @Nullable ModelResourceLocation knob,
                                   @Nullable ModelResourceLocation knobSmall,
                                   ModelResourceLocation checkOn, ModelResourceLocation checkOff) {
    }

    private static final Map<ResourceLocation, CompactObjParts> COMPACT_BY_ID = Map.ofEntries(
            Map.entry(PedalRegistry.WAH_ID, compactParts("aw_3", true, false)),
            Map.entry(PedalRegistry.DYNAMIC_WAH_ID, compactParts("dw_3", true, false)),
            Map.entry(PedalRegistry.TREMOLO_ID, compactParts("tr_2", true, true)),
            Map.entry(PedalRegistry.CHORUS_ID, compactParts("ch_1", true, false)),
            Map.entry(PedalRegistry.FLANGER_ID, compactParts("bf_3", true, false)),
            Map.entry(PedalRegistry.COMPRESSOR_ID, compactParts("cs_3", true, false)),
            Map.entry(PedalRegistry.OVERDRIVE_ID, compactParts("od_3", true, true)),
            Map.entry(PedalRegistry.TUBE_SCREAMER_ID, compactParts("ts_9", true, true)),
            Map.entry(PedalRegistry.SUPER_OVERDRIVE_ID, compactParts("sd_1", true, true)),
            Map.entry(PedalRegistry.DISTORTION_ID, compactParts("ds_1", true, true)),
            Map.entry(PedalRegistry.TUNER_ID, compactParts("tu_3", false, false)),
            Map.entry(PedalRegistry.DIGITAL_DELAY_ID, compactParts("dd_8", true, false)),
            Map.entry(PedalRegistry.REVERB_ID, compactParts("rv_6", true, false)),
            Map.entry(PedalRegistry.GRAPHIC_EQ_ID, compactParts("ge_7", true, false)),
            Map.entry(PedalRegistry.BLUES_DRIVER_ID, compactParts("bd_2", true, true)),
            Map.entry(PedalRegistry.NOISE_SUPPRESSOR_ID, compactParts("ns_2", true, false)),
            Map.entry(PedalRegistry.PHASE_90_ID, compactParts("phase_90", true, false)),
            Map.entry(PedalRegistry.BIG_MUFF_ID, compactParts("big_muff", true, false)),
            Map.entry(PedalRegistry.RAT_2_ID, compactParts("rat_2", true, false)));
    public static final List<ModelResourceLocation> COMPACT_PARTS = collectCompactParts();

    private static ModelResourceLocation mt2Part(String name) {
        return ModelResourceLocation.standalone(MediaSystems.id("block/metal_zone/" + name));
    }

    private static CompactObjParts compactParts(String dir, boolean hasKnobs, boolean hasSmallKnob) {
        String p = "block/compact_pedal/" + dir + "/";
        return new CompactObjParts(
                ModelResourceLocation.standalone(MediaSystems.id(p + "body")),
                ModelResourceLocation.standalone(MediaSystems.id(p + "tread")),
                hasKnobs ? ModelResourceLocation.standalone(MediaSystems.id(p + "knob")) : null,
                hasSmallKnob ? ModelResourceLocation.standalone(MediaSystems.id(p + "knob_small")) : null,
                ModelResourceLocation.standalone(MediaSystems.id(p + "check_on")),
                ModelResourceLocation.standalone(MediaSystems.id(p + "check_off")));
    }

    private static List<ModelResourceLocation> collectCompactParts() {
        List<ModelResourceLocation> list = new ArrayList<>();
        for (CompactObjParts p : COMPACT_BY_ID.values()) {
            list.add(p.body);
            list.add(p.tread);
            if (p.knob != null) list.add(p.knob);
            if (p.knobSmall != null) list.add(p.knobSmall);
            list.add(p.checkOn);
            list.add(p.checkOff);
        }
        return List.copyOf(list);
    }

    private static PsuObjParts psuParts(String variant) {
        return new PsuObjParts(
                ModelResourceLocation.standalone(MediaSystems.id("block/power_supply/" + variant + "/body")),
                ModelResourceLocation.standalone(MediaSystems.id("block/power_supply/" + variant + "/leds")));
    }

    private PedalMeshRenderer() {
    }

    /** Draws a complete pedal in 1.0x local space (0..16 scaled to 0..1 blocks), centered on (0.5, 0, 0.5). */
    public static void drawPedal(PoseStack pose, MultiBufferSource buffers, PedalSpec spec, PedalState state,
                                 boolean powered, long pressedAtNanos, long nowNanos,
                                 @Nullable PedalClientState.TunerReading tunerReading,
                                 boolean drawObjBody, int light, int overlay) {
        drawPedal(pose, buffers, spec, state, powered, pressedAtNanos, nowNanos, tunerReading, drawObjBody, true, light, overlay);
    }

    /**
     * Draws a pedal with optional omission of the live tuner LED display ({@code drawTunerLeds = false})
     * so cached static VBOs never rebuild while chromatic pitch readouts update every frame.
     */
    static void drawPedal(PoseStack pose, MultiBufferSource buffers, PedalSpec spec, PedalState state,
                          boolean powered, long pressedAtNanos, long nowNanos,
                          @Nullable PedalClientState.TunerReading tunerReading,
                          boolean drawObjBody, boolean drawTunerLeds, int light, int overlay) {
        if (spec.visuals.style() == PedalSpec.EnclosureStyle.METAL_ZONE_OBJ) {
            drawMetalZone(pose, buffers, spec, state, powered, pressedAtNanos, nowNanos, drawObjBody, light, overlay);
            return;
        }
        if (spec.visuals.style() == PedalSpec.EnclosureStyle.POWER_SUPPLY) {
            drawPowerSupplyObj(pose, buffers, spec, drawObjBody, light, overlay);
            return;
        }
        CompactObjParts compact = COMPACT_BY_ID.get(spec.id);
        if (compact != null) {
            drawCompactObj(pose, buffers, compact, spec, state, powered, pressedAtNanos, nowNanos,
                    tunerReading, drawObjBody, drawTunerLeds, light, overlay);
            return;
        }
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());
        switch (spec.visuals.style()) {
            case BOSS_COMPACT, BOUTIQUE_STOMP -> drawBossCompact(pose, solid, buffers, spec, state, powered, pressedAtNanos, nowNanos, light);
            case JUNCTION_BOX -> drawJunctionBox(pose, solid, spec, light);
            case RISER -> drawRiser(pose, solid, spec, light);
            default -> drawBossCompact(pose, solid, buffers, spec, state, powered, pressedAtNanos, nowNanos, light);
        }
    }

    /** Draws a translucent ghost preview of any pedal during in-world board placement. */
    public static void drawGhostPedal(PoseStack pose, MultiBufferSource buffers, PedalSpec spec, boolean valid) {
        int color = valid ? 0x66EE99 : 0xFF4444;
        int alpha = valid ? 115 : 145;
        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucent(Mesh.ATLAS));
        translucentBox(pose, out, spec.minX * UNIT, 0, spec.minZ * UNIT,
                spec.maxX * UNIT, spec.height * UNIT, spec.maxZ * UNIT, color, alpha);
        // Show subtle direction marker on front (footswitch side +Z) and knob/jack hints!
        if (spec.hasFootSwitch() && spec.footSwitch != null) {
            var fs = spec.footSwitch;
            translucentBox(pose, out, fs.minX() * UNIT, spec.height * UNIT, fs.minZ() * UNIT,
                    fs.maxX() * UNIT, (spec.height + 0.25f) * UNIT, fs.maxZ() * UNIT, valid ? 0xAAFFCC : 0xFF7777, alpha + 30);
        }
        for (var control : spec.controls) {
            float r = control.radius() * UNIT;
            translucentBox(pose, out, control.x() * UNIT - r, control.baseY() * UNIT, control.z() * UNIT - r,
                    control.x() * UNIT + r, control.topY() * UNIT, control.z() * UNIT + r, valid ? 0xCCFFEE : 0xFF8888, alpha + 20);
        }
        // Highlight jack directions so the player can plan realistic plug clearance while aiming!
        for (var jack : spec.jacks) {
            float jx = jack.x() * UNIT, jy = jack.y() * UNIT, jz = jack.z() * UNIT;
            float ex = jx + jack.dirX() * jack.clearance() * 0.65f * UNIT;
            float ez = jz + jack.dirZ() * jack.clearance() * 0.65f * UNIT;
            int jc = jack.kind().isDc() ? 0xFFCC44 : (jack.kind() == PedalSpec.JackKind.AUDIO_IN ? 0x55BBFF : 0xFF9944);
            translucentBox(pose, out, Math.min(jx, ex) - 0.015f, jy - 0.015f, Math.min(jz, ez) - 0.015f,
                    Math.max(jx, ex) + 0.015f, jy + 0.015f, Math.max(jz, ez) + 0.015f, jc, 140);
        }
    }

    private static void drawMetalZone(PoseStack pose, MultiBufferSource buffers, PedalSpec spec, PedalState state,
                                      boolean powered, long pressedAt, long now, boolean drawBody, int light, int overlay) {
        if (drawBody) {
            renderObjPart(MT2_BODY, pose, buffers, light, overlay);
        }
        pose.pushPose();
        pose.translate(0, 3.58f * UNIT, 5.48f * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(pressAngle(pressedAt, now, 2.75f)));
        pose.translate(0, -3.58f * UNIT, -5.48f * UNIT);
        renderObjPart(MT2_TREAD, pose, buffers, light, overlay);
        pose.popPose();

        for (var control : spec.controls) {
            ModelResourceLocation cap = switch (control.kind()) {
                case KNOB_OUTER -> MT2_OUTER;
                case KNOB_INNER -> MT2_INNER;
                default -> MT2_FULL;
            };
            pose.pushPose();
            pose.translate(control.x() * UNIT, 0, control.z() * UNIT);
            pose.mulPose(Axis.YP.rotationDegrees(135f - 2.7f * state.value(control.index())));
            pose.translate(-0.5f, 0, -0.5f);
            renderObjPart(cap, pose, buffers, light, overlay);
            pose.popPose();
        }
        boolean lit = powered && state.enabled();
        renderObjPart(lit ? MT2_CHECK_ON : MT2_CHECK_OFF, pose, buffers, lit ? Mesh.FULL_BRIGHT : light, overlay);
    }

    private static void renderObjPart(ModelResourceLocation id, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.solidBlockSheet()),
                null, mc.getModelManager().getModel(id), 1, 1, 1, light, overlay, ModelData.EMPTY, null);
    }

    private static void drawBossCompact(PoseStack pose, VertexConsumer solid, MultiBufferSource buffers,
                                        PedalSpec spec, PedalState state, boolean powered,
                                        long pressedAt, long now, int light) {
        drawBossCompactBody(pose, solid, spec, state, pressedAt, now, light);
        drawLed(pose, solid, buffers, spec, powered && state.enabled(), light);
    }

    private static void drawBossCompactBody(PoseStack pose, VertexConsumer solid, PedalSpec spec, PedalState state,
                                            long pressedAt, long now, int light) {
        int bodyColor = spec.visuals.caseColor();
        int darkRubber = 0x16171B;
        int deckColor = spec.visuals.faceColor();
        int accent = spec.visuals.accentColor();

        // Rubber base pad
        boxPx(pose, solid, spec.minX + 0.1f, 0, spec.minZ + 0.1f, spec.maxX - 0.1f, 0.35f, spec.maxZ - 0.1f, darkRubber, light);
        // Main lower chassis
        boxPx(pose, solid, spec.minX, 0.35f, spec.minZ, spec.maxX, 3.65f, spec.maxZ, bodyColor, light);
        // Elevated rear control deck (knobs sit here)
        boxPx(pose, solid, spec.minX + 0.05f, 3.65f, spec.minZ + 0.05f, spec.maxX - 0.05f, spec.height, 5.55f, bodyColor, light);
        // Recessed faceplate strip behind knobs
        boxPx(pose, solid, spec.minX + 0.35f, spec.height, spec.minZ + 0.35f, spec.maxX - 0.35f, spec.height + 0.05f, 5.25f, deckColor, light);
        // Subtle front accent pinstripe
        boxPx(pose, solid, spec.minX + 0.45f, spec.height + 0.05f, 4.95f, spec.maxX - 0.45f, spec.height + 0.08f, 5.20f, accent, light);

        // Hinged BOSS stomp treadle (animates downward when pressed!)
        pose.pushPose();
        if (spec.footSwitch != null) {
            pose.translate(0, spec.footSwitch.pivotY() * UNIT, spec.footSwitch.pivotZ() * UNIT);
            pose.mulPose(Axis.XP.rotationDegrees(pressAngle(pressedAt, now, spec.footSwitch.pressDegrees())));
            pose.translate(0, -spec.footSwitch.pivotY() * UNIT, -spec.footSwitch.pivotZ() * UNIT);
        }
        boxPx(pose, solid, spec.minX + 0.12f, 3.65f, 5.80f, spec.maxX - 0.12f, 4.10f, spec.maxZ - 0.15f, bodyColor, light);
        // Rubber grip pad on treadle
        boxPx(pose, solid, spec.minX + 0.45f, 4.10f, 9.20f, spec.maxX - 0.45f, 4.28f, spec.maxZ - 0.55f, darkRubber, light);
        // Front silver thumbscrew
        boxPx(pose, solid, 7.55f, 1.0f, spec.maxZ, 8.45f, 1.9f, spec.maxZ + 0.25f, 0xC4C8CE, light);
        pose.popPose();

        // Jacks + Controls (all on solid buffer before any emissive pass)
        drawJacks(pose, solid, spec, light);
        drawKnobs(pose, solid, spec, state, light);
    }

    private static void drawCompactObj(PoseStack pose, MultiBufferSource buffers, CompactObjParts parts,
                                       PedalSpec spec, PedalState state, boolean powered,
                                       long pressedAt, long now, @Nullable PedalClientState.TunerReading reading,
                                       boolean drawBody, boolean drawTunerLeds, int light, int overlay) {
        if (drawBody) {
            renderObjPart(parts.body, pose, buffers, light, overlay);
        }
        pose.pushPose();
        if (spec.footSwitch != null) {
            if (spec.footSwitch.pressDegrees() > 0.01f) {
                pose.translate(0, spec.footSwitch.pivotY() * UNIT, spec.footSwitch.pivotZ() * UNIT);
                pose.mulPose(Axis.XP.rotationDegrees(pressAngle(pressedAt, now, spec.footSwitch.pressDegrees())));
                pose.translate(0, -spec.footSwitch.pivotY() * UNIT, -spec.footSwitch.pivotZ() * UNIT);
            } else {
                // Real 3PDT chrome stomp-switch plunger (MXR / EHX / ProCo) depresses straight downward along -Y!
                pose.translate(0, -0.26f * UNIT * pressTravel(pressedAt, now), 0);
            }
        }
        renderObjPart(parts.tread, pose, buffers, light, overlay);
        pose.popPose();

        if (parts.knob != null) {
            for (var control : spec.controls) {
                pose.pushPose();
                if (control.kind() == PedalSpec.ControlKind.SLIDER) {
                    // BOSS GE-7 interactive 3D vertical fader glides smoothly from bottom (-15 dB) to top (+15 dB)
                    float zOff = (0.5f - state.value(control.index()) / 100f) * 2.20f;
                    pose.translate(control.x() * UNIT, 0, (control.z() + zOff) * UNIT);
                    pose.translate(-0.5f, 0, -0.5f);
                    renderObjPart(parts.knob, pose, buffers, light, overlay);
                } else {
                    ModelResourceLocation cap = (parts.knobSmall != null && control.radius() < 0.80f)
                            ? parts.knobSmall : parts.knob;
                    pose.translate(control.x() * UNIT, 0, control.z() * UNIT);
                    pose.mulPose(Axis.YP.rotationDegrees(135f - 2.7f * state.value(control.index())));
                    pose.translate(-0.5f, 0, -0.5f);
                    renderObjPart(cap, pose, buffers, light, overlay);
                }
                pose.popPose();
            }
        }
        boolean lit = powered && state.enabled();
        renderObjPart(lit ? parts.checkOn : parts.checkOff, pose, buffers, lit ? Mesh.FULL_BRIGHT : light, overlay);

        if (drawTunerLeds && spec.visuals.style() == PedalSpec.EnclosureStyle.TUNER) {
            drawTunerLedDisplay(pose, buffers, state, powered, reading, light);
        }
    }

    /** Crisp curved 15-bar LED chromatic arc meter + real 7-segment LED note readout inside the BOSS TU-3 OBJ window. */
    static void drawTunerLedDisplay(PoseStack pose, MultiBufferSource buffers, PedalState state,
                                    boolean powered, @Nullable PedalClientState.TunerReading reading, int light) {
        float y = 5.20f;
        int bars = 15;
        int centerIdx = bars / 2;
        int activeBar = -1;
        if (powered && reading != null) {
            activeBar = MsMath.clamp(Math.round(centerIdx + reading.cents() / 7f), 0, bars - 1);
        }
        // Unlit LED arc segments along the exact curved dark meter track of tu_3/controls.png
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());
        for (int i = 0; i < bars; i++) {
            boolean center = i == centerIdx;
            boolean on = powered && (i == activeBar || (reading == null && center && state.enabled()));
            if (on) continue;
            double rad = Math.toRadians(132.0 - i * (84.0 / (bars - 1)));
            float bx = (float) (4.24 + ((256.0 + 224.0 * Math.cos(rad)) / 512.0) * 7.52);
            float bz = (float) (0.76 + ((170.0 - 110.0 * Math.sin(rad)) / 256.0) * 4.63);
            boxPx(pose, solid, bx - 0.11f, y, bz - 0.13f, bx + 0.11f, y + 0.05f, bz + 0.13f,
                    center ? 0x102818 : 0x261012, light);
        }
        if (!powered) return;

        // Lit LED arc segments + bright red 7-segment note display (emissive full-bright)
        VertexConsumer em = buffers.getBuffer(Mesh.emissive());
        for (int i = 0; i < bars; i++) {
            boolean center = i == centerIdx;
            boolean on = i == activeBar || (reading == null && center && state.enabled());
            if (!on) continue;
            double rad = Math.toRadians(132.0 - i * (84.0 / (bars - 1)));
            float bx = (float) (4.24 + ((256.0 + 224.0 * Math.cos(rad)) / 512.0) * 7.52);
            float bz = (float) (0.76 + ((170.0 - 110.0 * Math.sin(rad)) / 256.0) * 4.63);
            boxPx(pose, em, bx - 0.11f, y, bz - 0.13f, bx + 0.11f, y + 0.06f, bz + 0.13f,
                    center ? 0x3BFF74 : 0xFF3A30, Mesh.FULL_BRIGHT);
        }

        if (reading != null) {
            int pitchClass = Math.floorMod(reading.midiNote(), 12);
            boolean inTune = Math.abs(reading.cents()) <= 8f;
            int col = inTune ? 0x4BFF7A : 0xFF382E;
            drawSevenSegNote(pose, em, 8.00f, y, 3.91f, pitchClass, col);
        } else if (state.enabled()) {
            // Two crisp center dash segments ("--") inside the 7-segment display when muted & awaiting signal
            boxPx(pose, em, 7.66f, y, 3.85f, 7.95f, y + 0.06f, 3.97f, 0xFF382E, Mesh.FULL_BRIGHT);
            boxPx(pose, em, 8.05f, y, 3.85f, 8.34f, y + 0.06f, 3.97f, 0xFF382E, Mesh.FULL_BRIGHT);
        }
    }

    /** Draws a crisp hardware 7-segment LED note letter (C..B + sharp dot) purely with glowing LED bars. */
    private static void drawSevenSegNote(PoseStack pose, VertexConsumer em, float cx, float y, float cz,
                                         int pitchClass, int color) {
        // Bitmask: bit0=top(a), bit1=topR(b), bit2=botR(c), bit3=bot(d), bit4=botL(e), bit5=topL(f), bit6=mid(g)
        int[] masks = {
                0b0111001, // C
                0b0111001, // C#
                0b1011110, // d
                0b1011110, // d#
                0b1111001, // E
                0b1110001, // F
                0b1110001, // F#
                0b0111101, // G
                0b0111101, // G#
                0b1110111, // A
                0b1110111, // A#
                0b1111100  // b
        };
        boolean sharp = pitchClass == 1 || pitchClass == 3 || pitchClass == 6 || pitchClass == 8 || pitchClass == 10;
        int m = masks[pitchClass];
        float hw = 0.34f, hh = 0.48f, t = 0.11f;
        float xL = cx - hw, xR = cx + hw;
        float zT = cz - hh, zM = cz, zB = cz + hh;
        if ((m & 1) != 0) boxPx(pose, em, xL + t * 0.6f, y, zT, xR - t * 0.6f, y + 0.06f, zT + t, color, Mesh.FULL_BRIGHT);
        if ((m & 2) != 0) boxPx(pose, em, xR - t, y, zT + t * 0.5f, xR, y + 0.06f, zM - t * 0.3f, color, Mesh.FULL_BRIGHT);
        if ((m & 4) != 0) boxPx(pose, em, xR - t, y, zM + t * 0.3f, xR, y + 0.06f, zB - t * 0.5f, color, Mesh.FULL_BRIGHT);
        if ((m & 8) != 0) boxPx(pose, em, xL + t * 0.6f, y, zB - t, xR - t * 0.6f, y + 0.06f, zB, color, Mesh.FULL_BRIGHT);
        if ((m & 16) != 0) boxPx(pose, em, xL, y, zM + t * 0.3f, xL + t, y + 0.06f, zB - t * 0.5f, color, Mesh.FULL_BRIGHT);
        if ((m & 32) != 0) boxPx(pose, em, xL, y, zT + t * 0.5f, xL + t, y + 0.06f, zM - t * 0.3f, color, Mesh.FULL_BRIGHT);
        if ((m & 64) != 0) boxPx(pose, em, xL + t * 0.6f, y, zM - t * 0.5f, xR - t * 0.6f, y + 0.06f, zM + t * 0.5f, color, Mesh.FULL_BRIGHT);
        if (sharp) {
            // Iconic BOSS TU-3 lower-right sharp LED dot right beside "-#"
            boxPx(pose, em, xR + 0.14f, y, zB - 0.18f, xR + 0.30f, y + 0.06f, zB - 0.02f, color, Mesh.FULL_BRIGHT);
        }
    }

    private static void drawJunctionBox(PoseStack pose, VertexConsumer solid, PedalSpec spec, int light) {
        boxPx(pose, solid, spec.minX, 0, spec.minZ, spec.maxX, spec.height, spec.maxZ, spec.visuals.caseColor(), light);
        boxPx(pose, solid, spec.minX + 0.3f, spec.height, spec.minZ + 0.3f, spec.maxX - 0.3f, spec.height + 0.08f, spec.maxZ - 0.3f,
                spec.visuals.faceColor(), light);
        // Subtle silkscreen routing bars showing Channel A (front-back) and Channel B
        boxPx(pose, solid, spec.minX + 0.7f, spec.height + 0.08f, 5.80f, spec.maxX - 0.7f, spec.height + 0.11f, 6.20f, 0x62B8FF, light);
        boxPx(pose, solid, spec.minX + 0.7f, spec.height + 0.08f, 9.80f, spec.maxX - 0.7f, spec.height + 0.11f, 10.20f, 0xFF9C4A, light);
        drawJacks(pose, solid, spec, light);
    }

    private static void drawPowerSupplyObj(PoseStack pose, MultiBufferSource buffers, PedalSpec spec,
                                           boolean drawBody, int light, int overlay) {
        PsuObjParts parts = PSU_BY_ID.getOrDefault(spec.id, PSU_VA08);
        if (drawBody) {
            renderObjPart(parts.body, pose, buffers, light, overlay);
        }
        // Battery-crafted isolated power supplies are always live: render LEDs & illuminated rocker switch full-bright!
        renderObjPart(parts.leds, pose, buffers, Mesh.FULL_BRIGHT, overlay);
    }

    private static void drawRiser(PoseStack pose, VertexConsumer solid, PedalSpec spec, int light) {
        // Metal platform top + 4 corner legs so cables can even pass beneath the riser!
        float topThick = 0.45f;
        boxPx(pose, solid, spec.minX, spec.height - topThick, spec.minZ, spec.maxX, spec.height, spec.maxZ, spec.visuals.caseColor(), light);
        // Velcro top surface
        boxPx(pose, solid, spec.minX + 0.25f, spec.height, spec.minZ + 0.25f, spec.maxX - 0.25f, spec.height + 0.06f, spec.maxZ - 0.25f,
                0x17181C, light);
        // Side rails / legs
        float leg = 0.75f;
        boxPx(pose, solid, spec.minX, 0, spec.minZ, spec.minX + leg, spec.height - topThick, spec.maxZ, spec.visuals.accentColor(), light);
        boxPx(pose, solid, spec.maxX - leg, 0, spec.minZ, spec.maxX, spec.height - topThick, spec.maxZ, spec.visuals.accentColor(), light);
    }

    private static void drawJacks(PoseStack pose, VertexConsumer solid, PedalSpec spec, int light) {
        for (var jack : spec.jacks) {
            float x = jack.x(), y = jack.y(), z = jack.z();
            int nutColor = jack.kind().isDc() ? 0x16171A : 0xC8CCD4;
            float r = jack.kind().isDc() ? 0.34f : 0.46f;
            float protrude = 0.22f;
            float x0 = x - r + Math.min(0, jack.dirX() * protrude);
            float x1 = x + r + Math.max(0, jack.dirX() * protrude);
            float z0 = z - r + Math.min(0, jack.dirZ() * protrude);
            float z1 = z + r + Math.max(0, jack.dirZ() * protrude);
            boxPx(pose, solid, x0, y - r, z0, x1, y + r, z1, nutColor, light);
            // Dark recessed socket center
            float hr = r * 0.52f;
            float ox = jack.dirX() * (protrude + 0.03f);
            float oz = jack.dirZ() * (protrude + 0.03f);
            boxPx(pose, solid, x + ox - hr, y - hr, z + oz - hr, x + ox + hr, y + hr, z + oz + hr, 0x090A0D, light);
        }
    }

    private static void drawKnobs(PoseStack pose, VertexConsumer solid, PedalSpec spec, PedalState state, int light) {
        for (var control : spec.controls) {
            float angle = 135f - 2.7f * state.value(control.index());
            pose.pushPose();
            pose.translate(control.x() * UNIT, control.baseY() * UNIT, control.z() * UNIT);
            pose.mulPose(Axis.YP.rotationDegrees(angle));
            float r = control.radius();
            float h = control.topY() - control.baseY();
            // Octagonal/cylindrical stepped knob skirt + cap
            boxPx(pose, solid, -r, 0, -r, r, h * 0.35f, r, 0x1A1B20, light);
            boxPx(pose, solid, -r * 0.86f, h * 0.35f, -r * 0.86f, r * 0.86f, h, r * 0.86f, spec.visuals.knobColor(), light);
            // Crisp ivory pointer indicator on top & front edge
            boxPx(pose, solid, -0.10f, h - 0.02f, -r * 0.84f, 0.10f, h + 0.05f, 0.10f, 0xF0EFE8, light);
            pose.popPose();
        }
    }

    private static void drawLed(PoseStack pose, VertexConsumer solid, MultiBufferSource buffers,
                                PedalSpec spec, boolean lit, int light) {
        if (spec.led == null) return;
        var led = spec.led;
        float r = led.radius();
        // Dark chrome bezel
        boxPx(pose, solid, led.x() - r * 1.35f, led.y() - 0.05f, led.z() - r * 1.35f,
                led.x() + r * 1.35f, led.y() + 0.08f, led.z() + r * 1.35f, 0x1E2026, light);
        if (lit) {
            VertexConsumer em = buffers.getBuffer(Mesh.emissive());
            boxPx(pose, em, led.x() - r, led.y() + 0.04f, led.z() - r,
                    led.x() + r, led.y() + 0.24f, led.z() + r, led.color(), Mesh.FULL_BRIGHT);
        } else {
            int dim = ((led.color() >> 16 & 255) / 5) << 16 | ((led.color() >> 8 & 255) / 5) << 8 | ((led.color() & 255) / 5);
            boxPx(pose, solid, led.x() - r, led.y() + 0.04f, led.z() - r,
                    led.x() + r, led.y() + 0.22f, led.z() + r, dim, light);
        }
    }

    /**
     * Draws a pedalboard frame in board-local (u, y, v) space where u ∈ [0, widthPx] and v ∈ [0, depthPx].
     */
    public static void drawBoardFrame(PoseStack pose, VertexConsumer solid, BoardSize size, BoardSize.Finish finish, int light) {
        float w = size.widthPx();
        float d = size.depthPx();
        if (finish.slatted) {
            drawSlattedBoard(pose, solid, size, finish, w, d, light);
        } else {
            drawCaseBoard(pose, solid, finish, w, d, light);
        }
    }

    private static void drawSlattedBoard(PoseStack pose, VertexConsumer solid, BoardSize size, BoardSize.Finish finish,
                                         float w, float d, int light) {
        float backY = size.slattedBackY;
        float frontY = size.slattedFrontY;
        float tilt = BoardGeometry.tiltDegrees(size, finish);
        float sideW = 0.65f;

        // Rubber corner feet touching floor (y=0)
        boxPx(pose, solid, 0.35f, 0, 0.35f, 1.75f, 0.35f, 1.75f, 0x121316, light);
        boxPx(pose, solid, w - 1.75f, 0, 0.35f, w - 0.35f, 0.35f, 1.75f, 0x121316, light);
        boxPx(pose, solid, 0.35f, 0, d - 1.75f, 1.75f, 0.35f, d - 0.35f, 0x121316, light);
        boxPx(pose, solid, w - 1.75f, 0, d - 1.75f, w - 0.35f, 0.35f, d - 0.35f, 0x121316, light);

        // Rear vertical riser legs & side frame pillars (open underneath so under-mounted PSU is visible!)
        boxPx(pose, solid, 0.25f, 0.35f, 0.30f, 0.25f + sideW, backY - 0.1f, 1.35f, finish.frameColor, light);
        boxPx(pose, solid, w - 0.25f - sideW, 0.35f, 0.30f, w - 0.25f, backY - 0.1f, 1.35f, finish.frameColor, light);
        boxPx(pose, solid, 0.25f, 0.35f, d - 1.35f, 0.25f + sideW, frontY - 0.05f, d - 0.30f, finish.frameColor, light);
        boxPx(pose, solid, w - 0.25f - sideW, 0.35f, d - 1.35f, w - 0.25f, frontY - 0.05f, d - 0.30f, finish.frameColor, light);

        // Sloped side stringers + horizontal slats tilted to match exact BoardGeometry.deckY(v)!
        pose.pushPose();
        pose.translate(0, backY * UNIT, 0);
        pose.mulPose(Axis.XP.rotationDegrees(tilt));
        float slopeLen = (float) Math.hypot(d, backY - frontY);

        // Left, right, and center structural side stringers
        boxPx(pose, solid, 0.25f, -0.75f, 0.25f, 0.25f + sideW, 0f, slopeLen - 0.25f, finish.frameColor, light);
        boxPx(pose, solid, w - 0.25f - sideW, -0.75f, 0.25f, w - 0.25f, 0f, slopeLen - 0.25f, finish.frameColor, light);
        if (size.widthBlocks >= 2) {
            float mid = w * 0.5f;
            boxPx(pose, solid, mid - 0.28f, -0.68f, 0.4f, mid + 0.28f, -0.15f, slopeLen - 0.4f, finish.frameColor, light);
        }

        // Horizontal slats with open gaps between rails + matte velcro strips on top!
        float usableStart = BoardGeometry.EDGE_MARGIN + 0.25f;
        float usableEnd = slopeLen - BoardGeometry.EDGE_MARGIN - 0.25f;
        int slats = size.slatCount;
        float pitch = (usableEnd - usableStart) / slats;
        float railWidth = pitch * 0.58f;
        for (int i = 0; i < slats; i++) {
            float z0 = usableStart + i * pitch;
            float z1 = z0 + railWidth;
            boxPx(pose, solid, 0.30f, -BoardGeometry.SLAT_THICKNESS, z0, w - 0.30f, 0f, z1, finish.railColor, light);
            // Velcro strip on top of each slat
            boxPx(pose, solid, 0.70f, 0f, z0 + 0.12f, w - 0.70f, 0.05f, z1 - 0.12f, finish.velcroColor, light);
        }
        pose.popPose();
    }

    private static void drawCaseBoard(PoseStack pose, VertexConsumer solid, BoardSize.Finish finish,
                                      float w, float d, int light) {
        float deckY = BoardGeometry.CASE_DECK_Y;
        float rimY = 1.85f;
        float rimT = 0.55f;

        // Bottom feet & base plate
        boxPx(pose, solid, 0.15f, 0, 0.15f, w - 0.15f, 0.25f, d - 0.15f, 0x121316, light);
        boxPx(pose, solid, 0.10f, 0.25f, 0.10f, w - 0.10f, deckY, d - 0.10f, finish.frameColor, light);
        // Velcro-lined interior floor
        boxPx(pose, solid, rimT, deckY, rimT, w - rimT, deckY + 0.04f, d - rimT, finish.velcroColor, light);

        // Perimeter hardcase rim walls
        boxPx(pose, solid, 0.10f, deckY, 0.10f, w - 0.10f, rimY, rimT, finish.frameColor, light);
        boxPx(pose, solid, 0.10f, deckY, d - rimT, w - 0.10f, rimY, d - 0.10f, finish.frameColor, light);
        boxPx(pose, solid, 0.10f, deckY, rimT, rimT, rimY, d - rimT, finish.frameColor, light);
        boxPx(pose, solid, w - rimT, deckY, rimT, w - 0.10f, rimY, d - rimT, finish.frameColor, light);

        // Metallic aluminum/brass top lip trim & reinforced corner protectors
        boxPx(pose, solid, 0.08f, rimY, 0.08f, w - 0.08f, rimY + 0.12f, rimT + 0.05f, finish.trimColor, light);
        boxPx(pose, solid, 0.08f, rimY, d - rimT - 0.05f, w - 0.08f, rimY + 0.12f, d - 0.08f, finish.trimColor, light);
        boxPx(pose, solid, 0.08f, rimY, rimT, rimT + 0.05f, rimY + 0.12f, d - rimT, finish.trimColor, light);
        boxPx(pose, solid, w - rimT - 0.05f, rimY, rimT, w - 0.08f, rimY + 0.12f, d - rimT, finish.trimColor, light);

        float corner = 1.25f;
        boxPx(pose, solid, 0.04f, 0.2f, 0.04f, corner, rimY + 0.15f, corner, finish.trimColor, light);
        boxPx(pose, solid, w - corner, 0.2f, 0.04f, w - 0.04f, rimY + 0.15f, corner, finish.trimColor, light);
        boxPx(pose, solid, 0.04f, 0.2f, d - corner, corner, rimY + 0.15f, d - 0.04f, finish.trimColor, light);
        boxPx(pose, solid, w - corner, 0.2f, d - corner, w - 0.04f, rimY + 0.15f, d - 0.04f, finish.trimColor, light);
    }

    public static boolean isPressing(long pressed, long now) {
        return pressed != 0 && now > pressed && (now - pressed) < 158_000_000L;
    }

    public static float pressTravel(long pressed, long now) {
        if (pressed == 0) return 0;
        double elapsed = (now - pressed) / 1e9;
        float travel = MsMath.clamp((float) Math.min(elapsed / .030, (0.158 - elapsed) / .128), 0f, 1f);
        return travel * travel * (3f - 2f * travel);
    }

    public static float pressAngle(long pressed, long now, float maxDeg) {
        if (pressed == 0 || maxDeg == 0) return 0;
        return maxDeg * pressTravel(pressed, now);
    }

    public static void boxPx(PoseStack pose, VertexConsumer out,
                             float x0, float y0, float z0, float x1, float y1, float z1, int color, int light) {
        Mesh.box(pose, out, x0 * UNIT, y0 * UNIT, z0 * UNIT, x1 * UNIT, y1 * UNIT, z1 * UNIT, color, light);
    }

    private static void translucentBox(PoseStack pose, VertexConsumer v,
                                       float x0, float y0, float z0, float x1, float y1, float z1, int color, int alpha) {
        int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
        float u = 12.5f / 64f, w = 4.5f / 64f;
        int light = Mesh.FULL_BRIGHT;
        quadAlpha(pose, v, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0, 1, 0, r, g, b, alpha, u, w, light);
        quadAlpha(pose, v, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0, -1, 0, r, g, b, alpha, u, w, light);
        quadAlpha(pose, v, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0, 0, -1, r, g, b, alpha, u, w, light);
        quadAlpha(pose, v, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, 0, 0, 1, r, g, b, alpha, u, w, light);
        quadAlpha(pose, v, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 1, 0, 0, r, g, b, alpha, u, w, light);
        quadAlpha(pose, v, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, -1, 0, 0, r, g, b, alpha, u, w, light);
    }

    private static void quadAlpha(PoseStack p, VertexConsumer v,
                                  float ax, float ay, float az, float bx, float by, float bz,
                                  float cx, float cy, float cz, float dx, float dy, float dz,
                                  float nx, float ny, float nz, int r, int g, int b, int a, float u, float w, int light) {
        v.addVertex(p.last(), ax, ay, az).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
        if (Mesh.reversed(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, nx, ny, nz)) {
            v.addVertex(p.last(), dx, dy, dz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
            v.addVertex(p.last(), cx, cy, cz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
            v.addVertex(p.last(), bx, by, bz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
        } else {
            v.addVertex(p.last(), bx, by, bz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
            v.addVertex(p.last(), cx, cy, cz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
            v.addVertex(p.last(), dx, dy, dz).setColor(r, g, b, a).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(), nx, ny, nz);
        }
    }
}
