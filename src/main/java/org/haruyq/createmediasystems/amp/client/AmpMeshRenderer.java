package org.haruyq.createmediasystems.amp.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.amp.AmpRegistry;
import org.haruyq.createmediasystems.amp.AmpSpec;
import org.haruyq.createmediasystems.amp.AmpSpec.ControlSpec;
import org.haruyq.createmediasystems.amp.AmpSpec.KnobStyle;
import org.haruyq.createmediasystems.amp.AmpSpec.LampSpec;
import org.haruyq.createmediasystems.amp.AmpState;

/**
 * High-detail 3D OBJ renderer for Guitar Amplifiers (Combos & Heads) and 4x12 Speaker Cabinets:
 * renders the standalone OBJ cabinet body (when used inside {@link AmpControlScreen}) plus
 * museum-grade standalone OBJ animated hardware parts (brand-accurate fluted/skirted/knurled/chicken-head knobs,
 * hex-nut & teardrop-bat chrome toggles, concave illuminated red rocker switches, diamond-cut pilot jewels,
 * and glossy channel indicator LEDs).
 */
public final class AmpMeshRenderer {
    private static final float UNIT = 1f / 16f;

    private static final Map<ResourceLocation, ModelResourceLocation> BODY_BY_ID = buildBodyMap();
    private static final Map<KnobStyle, ModelResourceLocation> KNOB_MODELS = buildKnobMap();
    private static final ModelResourceLocation TOGGLE_BASE = part("toggle_base");
    private static final ModelResourceLocation TOGGLE_BAT = part("toggle_bat");
    private static final ModelResourceLocation ROCKER_BEZEL = part("rocker_bezel");
    private static final ModelResourceLocation ROCKER_ON = part("rocker_paddle_on");
    private static final ModelResourceLocation ROCKER_OFF = part("rocker_paddle_off");
    private static final ModelResourceLocation JEWEL_BEZEL = part("jewel_bezel");
    private static final ModelResourceLocation JEWEL_ON = part("jewel_on");
    private static final ModelResourceLocation JEWEL_OFF = part("jewel_off");
    private static final ModelResourceLocation LED_BEZEL = part("led_bezel");
    private static final ModelResourceLocation LED_RED = part("led_red");
    private static final ModelResourceLocation LED_GREEN = part("led_green");
    private static final ModelResourceLocation LED_ORANGE = part("led_orange");
    private static final ModelResourceLocation LED_BLUE = part("led_blue");
    private static final ModelResourceLocation LED_OFF = part("led_off");

    public static final List<ModelResourceLocation> ALL_PARTS = collectAllParts();

    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(CreateMediaSystems.id("block/amp/parts/" + name));
    }

    private static Map<ResourceLocation, ModelResourceLocation> buildBodyMap() {
        Map<ResourceLocation, ModelResourceLocation> map = new LinkedHashMap<>();
        for (AmpSpec spec : AmpRegistry.all()) {
            map.put(spec.id, ModelResourceLocation.standalone(
                    CreateMediaSystems.id("block/amp/" + spec.id.getPath() + "/body")));
        }
        return map;
    }

    private static Map<KnobStyle, ModelResourceLocation> buildKnobMap() {
        Map<KnobStyle, ModelResourceLocation> map = new EnumMap<>(KnobStyle.class);
        map.put(KnobStyle.ROLAND_SILVER, part("knob_roland_silver"));
        map.put(KnobStyle.FENDER_SKIRTED, part("knob_fender_skirted"));
        map.put(KnobStyle.MARSHALL_GOLD, part("knob_marshall_gold"));
        map.put(KnobStyle.MESA_KNURLED, part("knob_mesa_knurled"));
        map.put(KnobStyle.EVH_CHICKEN_HEAD, part("knob_evh_chicken_head"));
        return map;
    }

    private static List<ModelResourceLocation> collectAllParts() {
        List<ModelResourceLocation> list = new ArrayList<>(BODY_BY_ID.values());
        list.addAll(KNOB_MODELS.values());
        list.addAll(List.of(
                TOGGLE_BASE, TOGGLE_BAT,
                ROCKER_BEZEL, ROCKER_ON, ROCKER_OFF,
                JEWEL_BEZEL, JEWEL_ON, JEWEL_OFF,
                LED_BEZEL, LED_RED, LED_GREEN, LED_ORANGE, LED_BLUE, LED_OFF));
        return List.copyOf(list);
    }

    private AmpMeshRenderer() {
    }

    /**
     * Draws one amplifier or cabinet in local 0..1 block coordinates (front facing +Z) using a single
     * {@link Sheets#cutoutBlockSheet()} batch (zero BufferBuilder interleaving).
     */
    public static void drawAmp(PoseStack pose, MultiBufferSource buffers, AmpSpec spec, AmpState state,
                               boolean drawBody, int light, int overlay) {
        if (!drawBody && spec.controls.isEmpty() && spec.powerLamp == null && spec.channelLamp == null) return;

        VertexConsumer cutout = buffers.getBuffer(Sheets.cutoutBlockSheet());

        if (drawBody) {
            ModelResourceLocation loc = BODY_BY_ID.get(spec.id);
            if (loc != null) {
                renderPart(pose, cutout, loc, light, overlay);
            }
        }

        if (spec.controls.isEmpty() && spec.powerLamp == null && spec.channelLamp == null) return;

        boolean powered = spec.isPowered(state);
        ModelResourceLocation knobModel = KNOB_MODELS.getOrDefault(spec.knobStyle, KNOB_MODELS.get(KnobStyle.MARSHALL_GOLD));

        // 1. Dynamic 3D front-panel controls (all high-detail standalone OBJ parts!)
        for (ControlSpec ctrl : spec.controls) {
            int val = state.value(ctrl.index());
            switch (ctrl.kind()) {
                case KNOB -> drawKnob(pose, cutout, knobModel, ctrl, ctrl.normalized(val), light, overlay);
                case TOGGLE_2WAY -> drawToggle(pose, cutout, ctrl, val != 0 ? 1 : -1, light, overlay);
                case SWITCH_3WAY -> drawToggle(pose, cutout, ctrl, val - 1, light, overlay);
                case ROCKER -> {
                    boolean on = val != 0;
                    boolean glow = on && (ctrl.name().equals("power") || powered);
                    drawRocker(pose, cutout, ctrl, on, glow, light, overlay);
                }
            }
        }

        // 2. Diamond-cut Power Jewel Pilot Lamp & Glossy Channel Indicator LED
        if (spec.powerLamp != null) {
            drawPowerJewel(pose, cutout, spec.powerLamp, powered, light, overlay);
        }
        if (spec.channelLamp != null) {
            var ch = spec.activeChannel(state);
            int color = ch != null ? ch.ledColor() : spec.channelLamp.color();
            drawChannelLed(pose, cutout, spec.channelLamp, color, powered, light, overlay);
        }
    }

    private static void drawKnob(PoseStack pose, VertexConsumer out, ModelResourceLocation knobModel,
                                 ControlSpec ctrl, float norm, int light, int overlay) {
        // Angle sweeps clockwise from 7 o'clock (+135 deg) to 5 o'clock (-135 deg) when viewed from +Z
        float angleDeg = 135f - norm * 270f;
        float s = ctrl.radius();
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        pose.mulPose(Axis.ZP.rotationDegrees(angleDeg));
        pose.scale(s, s, s);
        renderPart(pose, out, knobModel, light, overlay);
        pose.popPose();
    }

    private static void drawToggle(PoseStack pose, VertexConsumer out, ControlSpec ctrl,
                                   int tiltPos, int light, int overlay) {
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        renderPart(pose, out, TOGGLE_BASE, light, overlay);
        pose.translate(0f, 0f, 0.11f * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(-tiltPos * 26f));
        renderPart(pose, out, TOGGLE_BAT, light, overlay);
        pose.popPose();
    }

    private static void drawRocker(PoseStack pose, VertexConsumer out, ControlSpec ctrl,
                                   boolean on, boolean glow, int light, int overlay) {
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        renderPart(pose, out, ROCKER_BEZEL, light, overlay);
        pose.translate(0f, 0f, 0.08f * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(on ? -17f : 17f));
        renderPart(pose, out, glow ? ROCKER_ON : ROCKER_OFF,
                glow ? LightTexture.FULL_BRIGHT : light, overlay);
        pose.popPose();
    }

    private static void drawPowerJewel(PoseStack pose, VertexConsumer out, LampSpec lamp,
                                       boolean lit, int light, int overlay) {
        float s = lamp.radius();
        pose.pushPose();
        pose.translate(lamp.x() * UNIT, lamp.y() * UNIT, lamp.z() * UNIT);
        pose.scale(s, s, s);
        renderPart(pose, out, JEWEL_BEZEL, light, overlay);
        renderPart(pose, out, lit ? JEWEL_ON : JEWEL_OFF,
                lit ? LightTexture.FULL_BRIGHT : light, overlay);
        pose.popPose();
    }

    private static void drawChannelLed(PoseStack pose, VertexConsumer out, LampSpec lamp,
                                       int rgb, boolean lit, int light, int overlay) {
        float s = lamp.radius();
        pose.pushPose();
        pose.translate(lamp.x() * UNIT, lamp.y() * UNIT, lamp.z() * UNIT);
        pose.scale(s, s, s);
        renderPart(pose, out, LED_BEZEL, light, overlay);
        ModelResourceLocation dome = lit ? selectLedModel(rgb) : LED_OFF;
        renderPart(pose, out, dome, lit ? LightTexture.FULL_BRIGHT : light, overlay);
        pose.popPose();
    }

    private static ModelResourceLocation selectLedModel(int rgb) {
        int r = (rgb >> 16) & 255;
        int g = (rgb >> 8) & 255;
        int b = rgb & 255;
        if (b > r && b > g) return LED_BLUE;
        if (g > r && g >= b) return LED_GREEN;
        if (r > 180 && g > 100 && b < 80) return LED_ORANGE;
        return LED_RED;
    }

    private static void renderPart(PoseStack pose, VertexConsumer out, ModelResourceLocation loc,
                                   int light, int overlay) {
        var mc = Minecraft.getInstance();
        var model = mc.getModelManager().getModel(loc);
        mc.getBlockRenderer().getModelRenderer().renderModel(
                pose.last(), out, null, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, null);
    }
}
