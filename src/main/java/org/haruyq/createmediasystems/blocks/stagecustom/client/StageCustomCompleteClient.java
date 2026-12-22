package org.haruyq.createmediasystems.blocks.stagecustom.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomBlock;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomBlock.Entity.CymbalStrike;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals.Cymbal;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals.Pedal;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals.Plate;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals.Voice;

final class StageCustomCompleteClient {
    private static final ModelResourceLocation HARDWARE = StageCustomClient.part("complete_hardware");
    private static final ModelResourceLocation BEATER = StageCustomClient.part("kick_beater");
    private static final ModelResourceLocation KICK_BOARD = StageCustomClient.part("kick_footboard");
    private static final ModelResourceLocation HAT_BOARD = StageCustomClient.part("hat_footboard");
    private static final ModelResourceLocation CLUTCH = StageCustomClient.part("hat_clutch");
    private static final List<ModelResourceLocation> MODELS = List.of(HARDWARE, BEATER, KICK_BOARD, HAT_BOARD, CLUTCH);
    private static final Cymbal[] CYMBALS = Cymbal.values();
    private static final int SEGMENTS = 32;
    private static final float[] RADII = {.034f, .10f, .18f, .26f, .44f, .70f, 1f};
    private static final float[] COS = wave(true), SIN = wave(false);
    private static final PlateGeometry[] GEOMETRY = buildGeometry();
    private static final Vec3 KICK_HINGE = StageCustomCymbals.hinge(Pedal.KICK);
    private static final Vec3 HAT_HINGE = StageCustomCymbals.hinge(Pedal.HI_HAT);
    private static final Vec3 BEATER_AXLE = StageCustomCymbals.beaterAxle();

    private record PlateGeometry(Plate plate, float radius, float[] profileY, float[] slopeUp, float[] normUp,
                                 float[] slopeDown, float[] normDown) {}

    private StageCustomCompleteClient() {}

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> MODELS.forEach(event::register));
    }

    static void renderStaticHardware(PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        StageCustomClient.baked(HARDWARE, pose, buffers, light, overlay);
    }

    static void renderMovingHardware(double gap, float down, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        pivot(KICK_BOARD, KICK_HINGE, -10 * down, pose, buffers, light, overlay);
        pivot(BEATER, BEATER_AXLE, -32.2f * down, pose, buffers, light, overlay);
        pivot(HAT_BOARD, HAT_HINGE, (float) (-12 * (1 - gap / StageCustomCymbals.openGap())), pose, buffers, light, overlay);
        pose.pushPose();
        pose.translate(0, gap, 0);
        StageCustomClient.baked(CLUTCH, pose, buffers, light, overlay);
        pose.popPose();
    }

    static void renderRestingCymbals(double gap, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(CreateMediaSystems.id("block/stage_custom/cymbal_bronze"));
        var out = buffers.getBuffer(Sheets.solidBlockSheet());
        for (int c = 0; c < CYMBALS.length; c++) {
            var geom = GEOMETRY[c];
            Plate plate = geom.plate;
            pose.pushPose();
            pose.translate(.5 + plate.x(), plate.y(), .5 + plate.z());
            pose.mulPose(Axis.XP.rotationDegrees((float) plate.tilt()));
            if (CYMBALS[c] == Cymbal.HI_HAT) {
                cymbal(geom, pose.last(), out, atlas, 3, -.00145f, -1, 0f, 0f, 0f, light, overlay);
                cymbal(geom, pose.last(), out, atlas, 0, (float) gap, 1, 0f, 0f, 0f, light, overlay);
            } else {
                cymbal(geom, pose.last(), out, atlas, c, 0f, 1, 0f, 0f, 0f, light, overlay);
            }
            pose.popPose();
        }
    }

    static void renderAnimatedCymbals(StageCustomBlock.Entity kit, Motion motion, double gap, long now, PoseStack pose,
                                      MultiBufferSource buffers, int light, int overlay) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(CreateMediaSystems.id("block/stage_custom/cymbal_bronze"));
        var out = buffers.getBuffer(Sheets.solidBlockSheet());
        for (int c = 0; c < CYMBALS.length; c++) {
            Cymbal cymbal = CYMBALS[c];
            var geom = GEOMETRY[c];
            Plate plate = geom.plate;
            pose.pushPose();
            pose.translate(.5 + plate.x(), plate.y(), .5 + plate.z());
            pose.mulPose(Axis.XP.rotationDegrees((float) plate.tilt()));
            var strike = motion.latest[c];
            double ring = ring(cymbal, strike, now);
            float u = strike == null ? 0f : strike.u(), v = strike == null ? 0f : strike.v();
            if (cymbal == Cymbal.HI_HAT) {
                if (strike != null && strike.voice() == Voice.HAT_OPEN && !kit.hatOpen()) {
                    ring *= Math.pow(gap / StageCustomCymbals.openGap(), 2);
                }
                cymbal(geom, pose.last(), out, atlas, 3, -.00145f, -1, u, v, (float) (ring * .21), light, overlay);
                cymbal(geom, pose.last(), out, atlas, 0, (float) gap, 1, u, v, (float) ring, light, overlay);
            } else {
                cymbal(geom, pose.last(), out, atlas, c, 0f, 1, u, v, (float) ring, light, overlay);
            }
            pose.popPose();
        }
    }

    private static void pivot(ModelResourceLocation model, Vec3 axle, float angle, PoseStack pose, MultiBufferSource buffers,
                              int light, int overlay) {
        pose.pushPose();
        pose.translate(.5 + axle.x, axle.y, .5 + axle.z);
        pose.mulPose(Axis.XP.rotationDegrees(angle));
        pose.translate(-.5 - axle.x, -axle.y, -.5 - axle.z);
        StageCustomClient.baked(model, pose, buffers, light, overlay);
        pose.popPose();
    }

    private static double ring(Cymbal cymbal, CymbalStrike strike, long now) {
        if (strike == null) return 0;
        double age = Math.max(0, (now - strike.time()) / 1e9);
        if (age > .79) return 0;
        double size = switch (cymbal) {
            case HI_HAT -> strike.voice() == Voice.HAT_OPEN ? .009 : .004;
            case CRASH -> .026;
            case RIDE -> strike.voice() == Voice.RIDE_BELL ? .006 : .013;
        };
        double decay = cymbal == Cymbal.HI_HAT && strike.voice() != Voice.HAT_OPEN ? .055 : .190;
        double wave = -.58 * Math.exp(-age / .024) + .91 * Math.exp(-age / decay) * Math.sin(age * 66);
        return size * strike.strength() * wave;
    }

    private static void cymbal(PlateGeometry geom, PoseStack.Pose last, VertexConsumer out, TextureAtlasSprite atlas, int tile,
                               float offset, int bowlDirection, float hitU, float hitV, float ring, int light, int overlay) {
        float uBase = (tile % 2) * .5f + .25f;
        float vBase = (tile / 2) * .5f + .25f;
        float[] slopes = bowlDirection > 0 ? geom.slopeUp : geom.slopeDown;
        float[] norms = bowlDirection > 0 ? geom.normUp : geom.normDown;
        float radius = geom.radius;
        boolean moving = ring != 0f;
        for (int i = 1; i < RADII.length; i++) {
            float r0 = RADII[i - 1], r1 = RADII[i];
            float y0 = offset + bowlDirection * geom.profileY[i - 1];
            float y1 = offset + bowlDirection * geom.profileY[i];
            float slope = slopes[i];
            float ny = norms[i];
            float rad0 = r0 * radius, rad1 = r1 * radius;
            float r0Sq = r0 * r0, r1Sq = r1 * r1;
            for (int j = 0; j < SEGMENTS; j++) {
                float c0 = COS[j], s0 = SIN[j], c1 = COS[j + 1], s1 = SIN[j + 1];
                float dy00 = moving ? ring * r0Sq * (.56f + .44f * (c0 * hitU + s0 * hitV)) : 0f;
                float dy01 = moving ? ring * r0Sq * (.56f + .44f * (c1 * hitU + s1 * hitV)) : 0f;
                float dy10 = moving ? ring * r1Sq * (.56f + .44f * (c0 * hitU + s0 * hitV)) : 0f;
                float dy11 = moving ? ring * r1Sq * (.56f + .44f * (c1 * hitU + s1 * hitV)) : 0f;

                float u00 = atlas.getU(uBase + r0 * c0 * .246f), v00 = atlas.getV(vBase + r0 * s0 * .246f);
                float u01 = atlas.getU(uBase + r0 * c1 * .246f), v01 = atlas.getV(vBase + r0 * s1 * .246f);
                float u10 = atlas.getU(uBase + r1 * c0 * .246f), v10 = atlas.getV(vBase + r1 * s0 * .246f);
                float u11 = atlas.getU(uBase + r1 * c1 * .246f), v11 = atlas.getV(vBase + r1 * s1 * .246f);

                float nx0 = -slope * c0 * ny, nz0 = -slope * s0 * ny;
                float nx1 = -slope * c1 * ny, nz1 = -slope * s1 * ny;

                // Top face (face = +1, shade = 255)
                out.addVertex(last, rad0 * c1, y0 + dy01 + .00065f, rad0 * s1).setColor(255, 255, 255, 255).setUv(u01, v01).setOverlay(overlay).setLight(light).setNormal(last, nx1, ny, nz1);
                out.addVertex(last, rad1 * c1, y1 + dy11 + .00065f, rad1 * s1).setColor(255, 255, 255, 255).setUv(u11, v11).setOverlay(overlay).setLight(light).setNormal(last, nx1, ny, nz1);
                out.addVertex(last, rad1 * c0, y1 + dy10 + .00065f, rad1 * s0).setColor(255, 255, 255, 255).setUv(u10, v10).setOverlay(overlay).setLight(light).setNormal(last, nx0, ny, nz0);
                out.addVertex(last, rad0 * c0, y0 + dy00 + .00065f, rad0 * s0).setColor(255, 255, 255, 255).setUv(u00, v00).setOverlay(overlay).setLight(light).setNormal(last, nx0, ny, nz0);

                // Bottom face (face = -1, shade = 201)
                out.addVertex(last, rad0 * c0, y0 + dy00 - .00065f, rad0 * s0).setColor(201, 201, 201, 255).setUv(u00, v00).setOverlay(overlay).setLight(light).setNormal(last, -nx0, -ny, -nz0);
                out.addVertex(last, rad1 * c0, y1 + dy10 - .00065f, rad1 * s0).setColor(201, 201, 201, 255).setUv(u10, v10).setOverlay(overlay).setLight(light).setNormal(last, -nx0, -ny, -nz0);
                out.addVertex(last, rad1 * c1, y1 + dy11 - .00065f, rad1 * s1).setColor(201, 201, 201, 255).setUv(u11, v11).setOverlay(overlay).setLight(light).setNormal(last, -nx1, -ny, -nz1);
                out.addVertex(last, rad0 * c1, y0 + dy01 - .00065f, rad0 * s1).setColor(201, 201, 201, 255).setUv(u01, v01).setOverlay(overlay).setLight(light).setNormal(last, -nx1, -ny, -nz1);
            }
        }
    }

    private static PlateGeometry[] buildGeometry() {
        PlateGeometry[] result = new PlateGeometry[CYMBALS.length];
        for (int c = 0; c < CYMBALS.length; c++) {
            Plate plate = StageCustomCymbals.plate(CYMBALS[c]);
            float radius = (float) plate.radius();
            int n = RADII.length;
            float[] profileY = new float[n];
            for (int i = 0; i < n; i++) {
                profileY[i] = (float) plate.profile(RADII[i] * radius);
            }
            float[] slopeUp = new float[n], normUp = new float[n];
            float[] slopeDown = new float[n], normDown = new float[n];
            for (int i = 1; i < n; i++) {
                float dr = (RADII[i] - RADII[i - 1]) * radius;
                float su = (profileY[i] - profileY[i - 1]) / dr;
                slopeUp[i] = su;
                normUp[i] = (float) (1.0 / Math.sqrt(1.0 + su * su));
                slopeDown[i] = -su;
                normDown[i] = normUp[i];
            }
            result[c] = new PlateGeometry(plate, radius, profileY, slopeUp, normUp, slopeDown, normDown);
        }
        return result;
    }

    private static float[] wave(boolean cosine) {
        float[] data = new float[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = 2 * Math.PI * i / SEGMENTS;
            data[i] = (float) (cosine ? Math.cos(a) : Math.sin(a));
        }
        return data;
    }

    static final class Motion {
        final CymbalStrike[] latest = new CymbalStrike[CYMBALS.length];
        private double gap;
        private long lastFrame;

        Motion(boolean open) {
            gap = open ? StageCustomCymbals.openGap() : 0;
        }

        double advance(boolean open, long now) {
            double target = open ? StageCustomCymbals.openGap() : 0;
            if (lastFrame != 0 && gap != target) {
                gap += (target - gap) * -Math.expm1(-Math.max(0, now - lastFrame) / 26_000_000.0);
                if (Math.abs(target - gap) < 1e-4) gap = target;
            }
            lastFrame = now;
            return gap;
        }

        boolean isHatSettled(boolean open) {
            double target = open ? StageCustomCymbals.openGap() : 0;
            return gap == target;
        }

        boolean cymbalsResting(long now) {
            for (var strike : latest) {
                if (strike != null && Math.max(0, (now - strike.time()) / 1e9) <= .79) return false;
            }
            return true;
        }
    }
}
