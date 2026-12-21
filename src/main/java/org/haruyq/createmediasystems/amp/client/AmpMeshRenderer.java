package org.haruyq.createmediasystems.amp.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.amp.AmpRegistry;
import org.haruyq.createmediasystems.amp.AmpSpec;
import org.haruyq.createmediasystems.amp.AmpSpec.ControlKind;
import org.haruyq.createmediasystems.amp.AmpSpec.ControlSpec;
import org.haruyq.createmediasystems.amp.AmpSpec.KnobStyle;
import org.haruyq.createmediasystems.amp.AmpSpec.LampSpec;
import org.haruyq.createmediasystems.amp.AmpState;
import org.haruyq.createmediasystems.client.mesh.Mesh;

/**
 * 3D dynamic renderer for Guitar Amplifiers (Combos & Heads) and 4x12 Speaker Cabinets:
 * renders the standalone OBJ cabinet body (when used inside {@link AmpControlScreen}) plus
 * animated brand-accurate 3D knobs (Roland silver, Fender skirted, Marshall gold, Mesa knurled,
 * EVH cream chicken-head), flip toggles, illuminated red rocker switches, and glowing jewel/channel lamps.
 */
public final class AmpMeshRenderer {
    private static final float UNIT = 1f / 16f;
    private static final int SIDES = 10;
    private static final float[] COS = new float[SIDES];
    private static final float[] SIN = new float[SIDES];

    static {
        for (int i = 0; i < SIDES; i++) {
            double a = i * (Math.PI * 2.0 / SIDES);
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private static final Map<ResourceLocation, ModelResourceLocation> BODY_BY_ID = buildBodyMap();
    public static final List<ModelResourceLocation> BODY_PARTS = List.copyOf(BODY_BY_ID.values());

    private static Map<ResourceLocation, ModelResourceLocation> buildBodyMap() {
        Map<ResourceLocation, ModelResourceLocation> map = new LinkedHashMap<>();
        for (AmpSpec spec : AmpRegistry.all()) {
            map.put(spec.id, ModelResourceLocation.standalone(
                    CreateMediaSystems.id("block/amp/" + spec.id.getPath() + "/body")));
        }
        return map;
    }

    private AmpMeshRenderer() {
    }

    /**
     * Draws one amplifier or cabinet in local 0..1 block coordinates (front facing +Z).
     * Pass {@code drawBody = false} inside the live world BlockEntityRenderer (the chunk mesh already drew the OBJ body)
     * and {@code drawBody = true} inside {@link AmpControlScreen}.
     */
    public static void drawAmp(PoseStack pose, MultiBufferSource buffers, AmpSpec spec, AmpState state,
                               boolean drawBody, int light, int overlay) {
        if (drawBody) {
            ModelResourceLocation loc = BODY_BY_ID.get(spec.id);
            if (loc != null) {
                var model = Minecraft.getInstance().getModelManager().getModel(loc);
                var cutout = buffers.getBuffer(Sheets.cutoutBlockSheet());
                Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(
                        pose.last(), cutout, null, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, null);
            }
        }

        if (spec.controls.isEmpty() && spec.powerLamp == null && spec.channelLamp == null) return;

        boolean powered = spec.isPowered(state);

        // Pass 1: all solid geometry in a single Mesh.solid() batch (never interleave getBuffer calls on MultiBufferSource)
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());
        boolean hasEmissive = false;
        for (ControlSpec ctrl : spec.controls) {
            int val = state.value(ctrl.index());
            switch (ctrl.kind()) {
                case KNOB -> drawKnob(pose, solid, spec.knobStyle, ctrl, ctrl.normalized(val), light);
                case TOGGLE_2WAY -> drawToggle(pose, solid, ctrl, val != 0 ? 1 : -1, light);
                case SWITCH_3WAY -> drawToggle(pose, solid, ctrl, val - 1, light);
                case ROCKER -> {
                    boolean on = val != 0;
                    boolean glow = on && (ctrl.name().equals("power") || powered);
                    drawRockerSolid(pose, solid, ctrl, on, glow, light);
                    if (glow) hasEmissive = true;
                }
            }
        }
        if (spec.powerLamp != null) {
            drawLampSolid(pose, solid, spec.powerLamp, spec.powerLamp.color(), powered, light);
            if (powered) hasEmissive = true;
        }
        if (spec.channelLamp != null) {
            var ch = spec.activeChannel(state);
            int color = ch != null ? ch.ledColor() : spec.channelLamp.color();
            drawLampSolid(pose, solid, spec.channelLamp, color, powered, light);
            if (powered) hasEmissive = true;
        }

        // Pass 2: all glowing rockers & lit jewel/channel lamps in a single Mesh.emissive() batch
        if (hasEmissive) {
            VertexConsumer emissive = buffers.getBuffer(Mesh.emissive());
            for (ControlSpec ctrl : spec.controls) {
                if (ctrl.kind() != ControlKind.ROCKER) continue;
                boolean on = state.value(ctrl.index()) != 0;
                boolean glow = on && (ctrl.name().equals("power") || powered);
                if (glow) {
                    drawRockerEmissive(pose, emissive, ctrl, true);
                }
            }
            if (spec.powerLamp != null && powered) {
                drawLampEmissive(pose, emissive, spec.powerLamp, spec.powerLamp.color());
            }
            if (spec.channelLamp != null && powered) {
                var ch = spec.activeChannel(state);
                int color = ch != null ? ch.ledColor() : spec.channelLamp.color();
                drawLampEmissive(pose, emissive, spec.channelLamp, color);
            }
        }
    }

    private static void drawKnob(PoseStack pose, VertexConsumer out, KnobStyle style,
                                 ControlSpec ctrl, float norm, int light) {
        // Angle sweeps clockwise from 7 o'clock (+135 deg) to 5 o'clock (-135 deg) when viewed from +Z
        float angleDeg = 135f - norm * 270f;
        float r = ctrl.radius() * UNIT;
        float len = (style == KnobStyle.EVH_CHICKEN_HEAD ? 0.36f : 0.40f) * UNIT;

        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        pose.mulPose(Axis.ZP.rotationDegrees(angleDeg));

        switch (style) {
            case ROLAND_SILVER -> {
                cylinderZ(pose, out, 0f, len * 0.84f, r, 0x1E2026, light);
                cylinderZ(pose, out, len * 0.84f, len, r * 0.80f, 0xDCE0E6, light);
                // Crisp black pointer stripe along +Y on silver cap
                box(pose, out, -r * 0.12f, r * 0.10f, len - 0.002f, r * 0.12f, r * 0.88f, len + 0.004f, 0x101216, light);
            }
            case FENDER_SKIRTED -> {
                // Classic black skirted base + tapered top + crisp white pointer line!
                cylinderZ(pose, out, 0f, len * 0.30f, r * 1.08f, 0x16171A, light);
                cylinderZ(pose, out, len * 0.28f, len, r * 0.80f, 0x1B1C20, light);
                box(pose, out, -r * 0.11f, r * 0.05f, len - 0.002f, r * 0.11f, r * 0.88f, len + 0.004f, 0xF4F5F8, light);
            }
            case MARSHALL_GOLD -> {
                // Black fluted cylinder + gleaming gold top cap + black pointer line
                cylinderZ(pose, out, 0f, len * 0.82f, r, 0x18191C, light);
                cylinderZ(pose, out, len * 0.82f, len, r * 0.78f, 0xD8B04C, light);
                box(pose, out, -r * 0.12f, r * 0.10f, len - 0.002f, r * 0.12f, r * 0.84f, len + 0.004f, 0x141210, light);
            }
            case MESA_KNURLED -> {
                // Brushed chrome knurled dome + recessed black pointer slot
                cylinderZ(pose, out, 0f, len, r * 0.94f, 0xCFD6DF, light);
                box(pose, out, -r * 0.12f, r * 0.12f, len - 0.002f, r * 0.12f, r * 0.92f, len + 0.004f, 0x121418, light);
            }
            case EVH_CHICKEN_HEAD -> {
                // Iconic cream/ivory EVH chicken-head pointer knob!
                cylinderZ(pose, out, 0f, len * 0.72f, r * 0.62f, 0xF2EFE6, light);
                // Pointer beak extending cleanly to +Y with subtle tapered back tail to -Y
                box(pose, out, -r * 0.24f, -r * 0.42f, len * 0.15f, r * 0.24f, r * 1.06f, len, 0xF6F3EC, light);
                box(pose, out, -r * 0.08f, r * 0.20f, len - 0.001f, r * 0.08f, r * 1.04f, len + 0.003f, 0x22242A, light);
            }
        }
        pose.popPose();
    }

    private static void drawToggle(PoseStack pose, VertexConsumer out, ControlSpec ctrl, int tiltPos, int light) {
        // Chrome hex mounting nut + pivoting chrome toggle bat
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        cylinderZ(pose, out, 0f, 0.12f * UNIT, 0.20f * UNIT, 0xC8CFD8, light);
        float tiltDeg = -tiltPos * 26f; // +1 tilts UP, 0 straight out, -1 tilts DOWN
        pose.translate(0f, 0f, 0.10f * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(tiltDeg));
        cylinderZ(pose, out, 0f, 0.34f * UNIT, 0.085f * UNIT, 0xE2E7EE, light);
        pose.popPose();
    }

    private static void drawRockerSolid(PoseStack pose, VertexConsumer solid,
                                        ControlSpec ctrl, boolean on, boolean glow, int light) {
        float hw = 0.26f * UNIT;
        float hh = 0.36f * UNIT;
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT);
        // Black bezel frame
        box(pose, solid, -hw * 1.2f, -hh * 1.15f, 0f, hw * 1.2f, hh * 1.15f, 0.08f * UNIT, 0x16171A, light);
        if (!glow) {
            pose.translate(0f, 0f, 0.08f * UNIT);
            pose.mulPose(Axis.XP.rotationDegrees(on ? -18f : 18f));
            box(pose, solid, -hw, -hh, 0f, hw, hh, 0.22f * UNIT, 0x841614, light);
        }
        pose.popPose();
    }

    private static void drawRockerEmissive(PoseStack pose, VertexConsumer emissive, ControlSpec ctrl, boolean on) {
        float hw = 0.26f * UNIT;
        float hh = 0.36f * UNIT;
        pose.pushPose();
        pose.translate(ctrl.x() * UNIT, ctrl.y() * UNIT, ctrl.z() * UNIT + 0.08f * UNIT);
        pose.mulPose(Axis.XP.rotationDegrees(on ? -18f : 18f));
        box(pose, emissive, -hw, -hh, 0f, hw, hh, 0.22f * UNIT, 0xFF3A28, Mesh.FULL_BRIGHT);
        pose.popPose();
    }

    private static void drawLampSolid(PoseStack pose, VertexConsumer solid,
                                      LampSpec lamp, int color, boolean lit, int light) {
        float r = lamp.radius() * UNIT;
        pose.pushPose();
        pose.translate(lamp.x() * UNIT, lamp.y() * UNIT, lamp.z() * UNIT);
        // Chrome bezel ring
        cylinderZ(pose, solid, 0f, 0.10f * UNIT, r * 1.22f, 0xC6CDD6, light);
        if (!lit) {
            int dim = (((color >> 16) & 255) / 5 << 16) | (((color >> 8) & 255) / 5 << 8) | ((color & 255) / 5);
            cylinderZ(pose, solid, 0.08f * UNIT, 0.24f * UNIT, r, dim, light);
        }
        pose.popPose();
    }

    private static void drawLampEmissive(PoseStack pose, VertexConsumer emissive, LampSpec lamp, int color) {
        float r = lamp.radius() * UNIT;
        pose.pushPose();
        pose.translate(lamp.x() * UNIT, lamp.y() * UNIT, lamp.z() * UNIT);
        cylinderZ(pose, emissive, 0.08f * UNIT, 0.28f * UNIT, r, color, Mesh.FULL_BRIGHT);
        pose.popPose();
    }

    private static void cylinderZ(PoseStack pose, VertexConsumer out, float z0, float z1, float r, int color, int light) {
        for (int i = 0; i < SIDES; i++) {
            int j = (i + 1) % SIDES;
            float x0 = COS[i] * r, y0 = SIN[i] * r;
            float x1 = COS[j] * r, y1 = SIN[j] * r;
            float nx = (COS[i] + COS[j]) * 0.5f;
            float ny = (SIN[i] + SIN[j]) * 0.5f;
            Mesh.quad(pose, out, x0, y0, z0, x1, y1, z0, x1, y1, z1, x0, y0, z1, nx, ny, 0f, color, light);
        }
        // Front cap (+Z)
        for (int i = 1; i + 1 < SIDES; i += 2) {
            int i2 = Math.min(SIDES - 1, i + 2);
            Mesh.quad(pose, out,
                    COS[0] * r, SIN[0] * r, z1,
                    COS[i] * r, SIN[i] * r, z1,
                    COS[i + 1] * r, SIN[i + 1] * r, z1,
                    COS[i2] * r, SIN[i2] * r, z1,
                    0f, 0f, 1f, color, light);
        }
    }

    private static void box(PoseStack pose, VertexConsumer out,
                            float x0, float y0, float z0, float x1, float y1, float z1, int color, int light) {
        Mesh.quad(pose, out, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, color, light);
        Mesh.quad(pose, out, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, color, light);
        Mesh.quad(pose, out, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, color, light);
        Mesh.quad(pose, out, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, color, light);
        Mesh.quad(pose, out, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, color, light);
        Mesh.quad(pose, out, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, color, light);
    }
}
