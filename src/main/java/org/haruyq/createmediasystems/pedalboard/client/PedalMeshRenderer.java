package org.haruyq.createmediasystems.pedalboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.client.mesh.Mesh;
import org.haruyq.createmediasystems.pedalboard.BoardGeometry;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.jetbrains.annotations.Nullable;

/**
 * High-detail 3D renderer for all pedal enclosure styles (BOSS OBJ/compact, Tuner with live meter,
 * Power Supply, Junction Box, Riser), pedalboard frames (slatted & hardcase finishes), and translucent ghost previews.
 */
public final class PedalMeshRenderer {
    static final float UNIT = 1f / 16f;
    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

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

    private static ModelResourceLocation mt2Part(String name) {
        return ModelResourceLocation.standalone(CreateMediaSystems.id("block/metal_zone/" + name));
    }

    private static PsuObjParts psuParts(String variant) {
        return new PsuObjParts(
                ModelResourceLocation.standalone(CreateMediaSystems.id("block/power_supply/" + variant + "/body")),
                ModelResourceLocation.standalone(CreateMediaSystems.id("block/power_supply/" + variant + "/leds")));
    }

    private PedalMeshRenderer() {
    }

    /** Draws a complete pedal in 1.0x local space (0..16 scaled to 0..1 blocks), centered on (0.5, 0, 0.5). */
    public static void drawPedal(PoseStack pose, MultiBufferSource buffers, PedalSpec spec, PedalState state,
                                 boolean powered, long pressedAtNanos, long nowNanos,
                                 @Nullable PedalClientState.TunerReading tunerReading,
                                 boolean drawObjBody, int light, int overlay) {
        if (spec.visuals.style() == PedalSpec.EnclosureStyle.METAL_ZONE_OBJ) {
            drawMetalZone(pose, buffers, spec, state, powered, pressedAtNanos, nowNanos, drawObjBody, light, overlay);
            return;
        }
        if (spec.visuals.style() == PedalSpec.EnclosureStyle.POWER_SUPPLY) {
            drawPowerSupplyObj(pose, buffers, spec, drawObjBody, light, overlay);
            return;
        }
        VertexConsumer solid = buffers.getBuffer(Mesh.solid());
        switch (spec.visuals.style()) {
            case BOSS_COMPACT, BOUTIQUE_STOMP -> drawBossCompact(pose, solid, buffers, spec, state, powered, pressedAtNanos, nowNanos, light);
            case TUNER -> drawTuner(pose, solid, buffers, spec, state, powered, pressedAtNanos, nowNanos, tunerReading, light);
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

    private static void drawTuner(PoseStack pose, VertexConsumer solid, MultiBufferSource buffers,
                                  PedalSpec spec, PedalState state, boolean powered,
                                  long pressedAt, long now, @Nullable PedalClientState.TunerReading reading, int light) {
        // Draw ALL solid geometry first so we never touch `solid` after switching to `Mesh.emissive()`.
        drawBossCompactBody(pose, solid, spec, state, pressedAt, now, light);
        // Glossy black display screen on the upper half of the tuner
        boxPx(pose, solid, 4.55f, spec.height + 0.02f, 1.45f, 11.45f, spec.height + 0.14f, 5.35f, 0x0A0C10, light);

        int activeBar = -1;
        if (powered && reading != null) {
            activeBar = Math.clamp(Math.round(5f + reading.cents() / 10f), 0, 10);
        }
        // Unlit LED bars on solid buffer
        for (int i = 0; i < 11; i++) {
            boolean center = i == 5;
            boolean on = powered && ((i == activeBar) || (reading == null && center && state.enabled()));
            if (on) continue;
            float bx0 = 4.95f + i * 0.56f;
            float bx1 = bx0 + 0.36f;
            int col = center ? 0x102818 : 0x281010;
            boxPx(pose, solid, bx0, spec.height + 0.14f, 1.85f, bx1, spec.height + 0.19f, 2.55f, col, light);
        }

        // Status LED (bezel on solid, then optional emissive dot)
        drawLed(pose, solid, buffers, spec, powered && state.enabled(), light);
        if (!powered) return;

        // Lit LED meter bars on emissive buffer
        VertexConsumer lit = buffers.getBuffer(Mesh.emissive());
        for (int i = 0; i < 11; i++) {
            boolean center = i == 5;
            boolean on = (i == activeBar) || (reading == null && center && state.enabled());
            if (!on) continue;
            float bx0 = 4.95f + i * 0.56f;
            float bx1 = bx0 + 0.36f;
            int col = center ? 0x3BFF6E : 0xFF3A30;
            boxPx(pose, lit, bx0, spec.height + 0.14f, 1.85f, bx1, spec.height + 0.19f, 2.55f, col, Mesh.FULL_BRIGHT);
        }

        // Render live detected note letter (e.g. "E", "A#", "G") onto the tuner screen!
        String label = reading != null ? NOTE_NAMES[Math.floorMod(reading.midiNote(), 12)] : (state.enabled() ? "--" : "");
        if (!label.isEmpty()) {
            Font font = Minecraft.getInstance().font;
            pose.pushPose();
            pose.translate(8.0f * UNIT, (spec.height + 0.21f) * UNIT, 3.85f * UNIT);
            pose.mulPose(Axis.XP.rotationDegrees(90f));
            float textScale = 0.018f;
            pose.scale(textScale, textScale, textScale);
            int w = font.width(label);
            int textColor = reading != null && Math.abs(reading.cents()) <= 8f ? 0xFF4BFF7A : 0xFFFF5A4A;
            font.drawInBatch(label, -w * 0.5f, -4f, textColor, false, pose.last().pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, Mesh.FULL_BRIGHT);
            pose.popPose();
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

    public static float pressAngle(long pressed, long now, float maxDeg) {
        if (pressed == 0 || maxDeg == 0) return 0;
        double elapsed = (now - pressed) / 1e9;
        float travel = Math.clamp((float) Math.min(elapsed / .030, (0.158 - elapsed) / .128), 0f, 1f);
        return maxDeg * travel * travel * (3f - 2f * travel);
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
