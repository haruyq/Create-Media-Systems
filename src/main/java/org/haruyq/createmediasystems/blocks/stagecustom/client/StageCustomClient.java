package org.haruyq.createmediasystems.blocks.stagecustom.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomBlock.Entity.CymbalStrike;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomBlock.Entity.Strike;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomBlock;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals.Voice;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomCymbals;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomFeature;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomLayout.Drum;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomLayout;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomMidi;
import org.haruyq.createmediasystems.client.BlockMeshCache;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class StageCustomClient implements BlockEntityRenderer<StageCustomBlock.Entity> {
    private static final ModelResourceLocation BODY = part("kit");
    private static final ModelResourceLocation WIRES = part("snare_wires");
    private static final ModelResourceLocation STICK = part("stick");
    private static final ResourceLocation SKINS = CreateMediaSystems.id("block/stage_custom/heads");
    private static final Drum[] DRUMS = Drum.values();
    private static final int SEGMENTS = 24;
    private static final int FLEX_RINGS = 4;
    private static final int SLOT_STATIC = 0;
    private static final int SLOT_RESTING_PARTS = 1;
    private static final int SLOT_RESTING_CYMBALS = 2;
    private static final float[] SINE = trig(true), COSINE = trig(false);
    private static final Map<StageCustomBlock.Entity, Motion> MOTIONS = new WeakHashMap<>();

    private enum Skin {
        CLEAR(true), BLACK(false), COATED(false), KICK_CLEAR(true);

        final boolean transparent;

        Skin(boolean transparent) {
            this.transparent = transparent;
        }
    }

    private StageCustomClient() {}

    public static void register(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(StageCustomFeature.ENTITY.get(), context -> new StageCustomClient()));
        bus.addListener((ModelEvent.RegisterAdditional event) -> List.of(BODY, WIRES, STICK).forEach(event::register));
        StageCustomCompleteClient.register(bus);
        StageCustomAudio.register();
        StageCustomMidi.opener(StageCustomClient::open);
        WorldEvents.onLevelChanged(MOTIONS::clear);
    }

    private static void open(BlockPos root) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || (mc.screen != null && !(mc.screen instanceof StageCustomMidiScreen))) return;
        var kit = StageCustomMidi.reachable(mc.player, root);
        if (kit != null) mc.setScreen(new StageCustomMidiScreen(kit));
    }

    static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(CreateMediaSystems.id("block/stage_custom/" + name));
    }

    @Override
    public AABB getRenderBoundingBox(StageCustomBlock.Entity kit) {
        return new AABB(kit.getBlockPos()).inflate(StageCustomBlock.isComplete(kit.getBlockState()) ? 2 : 1);
    }

    @Override
    public void render(StageCustomBlock.Entity kit, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (kit.getLevel() == null) return;
        StageCustomAudio.prepare();
        var motion = MOTIONS.computeIfAbsent(kit, Motion::new);
        kit.drainStrikes().forEach(motion::strike);
        kit.drainCymbalStrikes().forEach(motion::strike);
        long now = System.nanoTime();
        var state = kit.getBlockState();
        var facing = state.getValue(StageCustomBlock.FACING);
        float scale = StageCustomBlock.scale(state);
        boolean complete = motion.complete != null;
        boolean hatOpen = complete && kit.hatOpen();
        double gap = complete ? motion.complete.advance(hatOpen, now) : 0;
        int above = LevelRenderer.getLightColor(kit.getLevel(), kit.getBlockPos().above());
        var skins = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(SKINS);

        long baseHash = BlockMeshCache.hashInit();
        baseHash = BlockMeshCache.hashInt(baseHash, facing.ordinal());
        baseHash = BlockMeshCache.hashBool(baseHash, state.getValue(StageCustomBlock.LARGE));
        baseHash = BlockMeshCache.hashBool(baseHash, complete);
        baseHash = BlockMeshCache.hashInt(baseHash, above);
        baseHash = BlockMeshCache.hashInt(baseHash, overlay);

        // Slot 0: permanently static opaque shells, hoops, lugs, and stand hardware (never rebuilds on strikes).
        BlockMeshCache.render(kit, SLOT_STATIC, pose, buffers, baseHash, (p, b) -> {
            p.pushPose();
            applyKitTransform(p, facing, scale);
            baked(BODY, p, b, above, overlay);
            if (complete) StageCustomCompleteClient.renderStaticHardware(p, b, above, overlay);
            p.popPose();
        });

        Strike bass = motion.drums[Drum.BASS.ordinal()];
        Strike snare = motion.drums[Drum.SNARE.ordinal()];
        double bassAge = seconds(bass, now);
        double snareAge = seconds(snare, now);
        boolean hatSettled = !complete || motion.complete.isHatSettled(hatOpen);
        boolean partsResting = bassAge >= .36 && snareAge >= .36 && hatSettled;

        // Slot 1: resting snare wires, opaque heads (black/coated), pedals, beater, and hi-hat clutch.
        if (partsResting) {
            long partsHash = BlockMeshCache.hashBool(baseHash, hatOpen);
            BlockMeshCache.render(kit, SLOT_RESTING_PARTS, pose, buffers, partsHash, (p, b) -> {
                p.pushPose();
                applyKitTransform(p, facing, scale);
                baked(WIRES, p, b, above, overlay);
                if (complete) StageCustomCompleteClient.renderMovingHardware(gap, 0f, p, b, above, overlay);
                renderOpaqueHeads(null, null, 0f, 0f, p, b, skins, above, overlay);
                p.popPose();
            });
        }

        boolean cymbalsResting = complete && hatSettled && motion.complete.cymbalsResting(now);
        if (cymbalsResting) {
            // Slot 2: resting cymbals (cached independently so drum strikes never redraw cymbals).
            long cymbalsHash = BlockMeshCache.hashBool(baseHash, hatOpen);
            BlockMeshCache.render(kit, SLOT_RESTING_CYMBALS, pose, buffers, cymbalsHash, (p, b) -> {
                p.pushPose();
                applyKitTransform(p, facing, scale);
                StageCustomCompleteClient.renderRestingCymbals(gap, p, b, above, overlay);
                p.popPose();
            });
        }

        // Dynamic parts (when animating) + deferred translucent clear heads (kept on vanilla's sorted translucent sheet).
        pose.pushPose();
        applyKitTransform(pose, facing, scale);
        if (!partsResting) {
            renderWires(snare, snareAge, pose, buffers, above, overlay);
            if (complete) {
                float down = bassAge >= .26 ? 0f : (float) Math.exp(-bassAge * 18);
                StageCustomCompleteClient.renderMovingHardware(gap, down, pose, buffers, above, overlay);
            }
            renderOpaqueHeads(bass, snare, motion(Drum.BASS, bass, bassAge), motion(Drum.SNARE, snare, snareAge),
                    pose, buffers, skins, above, overlay);
        }
        if (complete && !cymbalsResting) {
            StageCustomCompleteClient.renderAnimatedCymbals(kit, motion.complete, gap, now, pose, buffers, above, overlay);
        }
        for (int i = 0; i < motion.sticks.length; i++) {
            var strike = motion.sticks[i];
            if (strike != null && !renderStick(strike, now, pose, buffers, above, overlay)) {
                motion.sticks[i] = null;
            }
        }
        for (Drum drum : DRUMS) renderClearHeads(drum, motion.drums[drum.ordinal()], now, pose, buffers, skins, above, overlay);
        pose.popPose();
    }

    private static void applyKitTransform(PoseStack pose, Direction facing, float scale) {
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.scale(scale, scale, scale);
        pose.translate(-.5, 0, -.5);
    }

    static void baked(ModelResourceLocation model, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.solidBlockSheet()),
                null, mc.getModelManager().getModel(model), 1, 1, 1, light, overlay, ModelData.EMPTY, null);
    }

    private static void renderWires(Strike snare, double age, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        double buzz = age < .17 ? snare.strength() * .0022 * Math.sin(age * 120) * Math.exp(-age / .048) : 0;
        var normal = StageCustomLayout.shell(Drum.SNARE).normal();
        pose.pushPose();
        pose.translate(normal.x * buzz, normal.y * buzz, normal.z * buzz);
        baked(WIRES, pose, buffers, light, overlay);
        pose.popPose();
    }

    private static boolean renderStick(Stick strike, long now, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        double age = Math.max(0, (now - strike.time()) / 1e9);
        if (age >= .225) return false;
        double rebound = (1 - Math.exp(-age * 33)) * (.095 + .06 * strike.strength());
        Vec3 tip = strike.contact().add(strike.normal().scale(rebound + .004));
        double side = strike.hand() == 0 ? -.165 : .165;
        Vec3 grip = new Vec3(tip.x + side, strike.contact().y + .24, strike.contact().z + .29);
        Vec3 shaft = grip.subtract(tip).normalize();
        pose.pushPose();
        pose.translate(.5 + tip.x, tip.y, .5 + tip.z);
        pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0),
                new Vector3f((float) shaft.x, (float) shaft.y, (float) shaft.z)));
        baked(STICK, pose, buffers, light, overlay);
        pose.popPose();
        return true;
    }

    private static void renderOpaqueHeads(Strike bass, Strike snare, float bassMotion, float snareMotion, PoseStack pose,
                                          MultiBufferSource buffers, TextureAtlasSprite skins, int light, int overlay) {
        var bassShell = StageCustomLayout.shell(Drum.BASS);
        pose.pushPose();
        pose.translate(.5 + bassShell.x(), bassShell.y(), .5 + bassShell.z());
        pose.mulPose(Axis.XP.rotationDegrees((float) bassShell.tilt()));
        disk(buffers, pose, skins, Skin.BLACK, (float) bassShell.headRadius(), (float) -bassShell.depthMetres(),
                -bassMotion * .37f, bass, light, overlay);
        pose.popPose();

        var snareShell = StageCustomLayout.shell(Drum.SNARE);
        pose.pushPose();
        pose.translate(.5 + snareShell.x(), snareShell.y(), .5 + snareShell.z());
        pose.mulPose(Axis.XP.rotationDegrees((float) snareShell.tilt()));
        disk(buffers, pose, skins, Skin.COATED, (float) snareShell.headRadius(), 0, snareMotion, snare, light, overlay);
        pose.popPose();
    }

    private static void renderClearHeads(Drum drum, Strike strike, long now, PoseStack pose, MultiBufferSource buffers,
                                         TextureAtlasSprite skins, int light, int overlay) {
        var shell = StageCustomLayout.shell(drum);
        pose.pushPose();
        pose.translate(.5 + shell.x(), shell.y(), .5 + shell.z());
        pose.mulPose(Axis.XP.rotationDegrees((float) shell.tilt()));
        float radius = (float) shell.headRadius();
        float depth = (float) shell.depthMetres();
        double age = seconds(strike, now);
        float movement = motion(drum, strike, age);
        if (drum == Drum.BASS) {
            disk(buffers, pose, skins, Skin.KICK_CLEAR, radius, 0, movement, strike, light, overlay);
        } else if (drum == Drum.SNARE) {
            disk(buffers, pose, skins, Skin.CLEAR, radius, -depth, -movement * .37f, strike, light, overlay);
        } else {
            disk(buffers, pose, skins, Skin.CLEAR, radius, 0, movement, strike, light, overlay);
            disk(buffers, pose, skins, Skin.CLEAR, radius, -depth, -movement * .37f, strike, light, overlay);
        }
        pose.popPose();
    }

    private static float motion(Drum drum, Strike strike, double age) {
        if (age >= .36) return 0;
        double size = drum == Drum.BASS ? .012 : .009;
        double restitution = .63 * Math.exp(-age / .020) + .37 * Math.exp(-age / .084) * Math.cos(age * 69);
        return (float) (-size * strike.strength() * restitution);
    }

    private static double seconds(Strike strike, long now) {
        return strike == null ? Double.POSITIVE_INFINITY : Math.max(0, (now - strike.time()) / 1e9);
    }

    private static void disk(MultiBufferSource buffers, PoseStack pose, TextureAtlasSprite skins, Skin skin, float radius,
                             float height, float motion, Strike strike, int light, int overlay) {
        // Keep clear heads on the same deferred translucent sheet as other block models. The opaque shell and the
        // opposite head have to write depth before the batter film can reveal them through its highlights.
        var out = buffers.getBuffer(skin.transparent ? Sheets.translucentCullBlockSheet() : Sheets.cutoutBlockSheet());
        var last = pose.last();
        if (Math.abs(motion) <= .00005f) {
            // Flat idle head: quad-decompose the convex 24-gon directly (11 quads/side instead of 48 triangles/side).
            for (int face = -1; face <= 1; face += 2) {
                for (int k = 1; k + 2 < SEGMENTS; k += 2) {
                    int i1 = face == 1 ? SEGMENTS - k : k;
                    int i2 = face == 1 ? SEGMENTS - (k + 1) : k + 1;
                    int i3 = face == 1 ? SEGMENTS - (k + 2) : k + 2;
                    flatSkinVertex(last, out, skins, skin, radius, height, 0, face, light, overlay);
                    flatSkinVertex(last, out, skins, skin, radius, height, i1, face, light, overlay);
                    flatSkinVertex(last, out, skins, skin, radius, height, i2, face, light, overlay);
                    flatSkinVertex(last, out, skins, skin, radius, height, i3, face, light, overlay);
                }
            }
            return;
        }
        float hitU = strike == null ? 0 : strike.u(), hitV = strike == null ? 0 : strike.v();
        for (int face = -1; face <= 1; face += 2) {
            for (int ring = 0; ring < FLEX_RINGS; ring++) {
                float inner = ring / (float) FLEX_RINGS, outer = (ring + 1) / (float) FLEX_RINGS;
                for (int i = 0; i < SEGMENTS; i++) {
                    int a = face == 1 ? i + 1 : i, b = face == 1 ? i : i + 1;
                    skinVertex(last, out, skins, skin, radius, height, motion, hitU, hitV, inner, a, face, light, overlay);
                    skinVertex(last, out, skins, skin, radius, height, motion, hitU, hitV, outer, a, face, light, overlay);
                    skinVertex(last, out, skins, skin, radius, height, motion, hitU, hitV, outer, b, face, light, overlay);
                    skinVertex(last, out, skins, skin, radius, height, motion, hitU, hitV, inner, b, face, light, overlay);
                }
            }
        }
    }

    private static void flatSkinVertex(PoseStack.Pose last, VertexConsumer out, TextureAtlasSprite skins, Skin skin,
                                       float radius, float height, int angle, int face, int light, int overlay) {
        float u = COSINE[angle], v = SINE[angle];
        float textureX = (skin.ordinal() % 2) * .5f + .25f + (skin == Skin.BLACK ? -u : u) * .248f;
        float textureY = (skin.ordinal() / 2) * .5f + .25f + v * .248f;
        if (skin == Skin.BLACK && face == 1) textureY = .40f;
        out.addVertex(last, u * radius, height, v * radius)
                .setColor(255, 255, 255, 255).setUv(skins.getU(textureX), skins.getV(textureY)).setOverlay(overlay)
                .setLight(light).setNormal(last, 0, face, 0);
    }

    private static void skinVertex(PoseStack.Pose last, VertexConsumer out, TextureAtlasSprite skins, Skin skin, float radius,
                                   float height, float motion, float hitU, float hitV, float distance, int angle, int face,
                                   int light, int overlay) {
        float u = distance * COSINE[angle], v = distance * SINE[angle];
        float x = u - hitU, z = v - hitV;
        float flex = (1 - distance * distance) * (.38f + .62f / (1 + 4 * (x * x + z * z)));
        float textureX = (skin.ordinal() % 2) * .5f + .25f + (skin == Skin.BLACK ? -u : u) * .248f;
        float textureY = (skin.ordinal() / 2) * .5f + .25f + v * .248f;
        if (skin == Skin.BLACK && face == 1) textureY = .40f;
        out.addVertex(last, u * radius, height + motion * flex, v * radius)
                .setColor(255, 255, 255, 255).setUv(skins.getU(textureX), skins.getV(textureY)).setOverlay(overlay)
                .setLight(light).setNormal(last, 0, face, 0);
    }

    private static float[] trig(boolean sine) {
        float[] values = new float[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / SEGMENTS;
            values[i] = (float) (sine ? Math.sin(angle) : Math.cos(angle));
        }
        return values;
    }

    private record Stick(Vec3 contact, Vec3 normal, float strength, int hand, long time) {}

    private static final class Motion {
        private final Strike[] drums = new Strike[DRUMS.length];
        private final Stick[] sticks = new Stick[2];
        private final StageCustomCompleteClient.Motion complete;

        Motion(StageCustomBlock.Entity kit) {
            complete = StageCustomBlock.isComplete(kit.getBlockState()) ? new StageCustomCompleteClient.Motion(kit.hatOpen()) : null;
        }

        void strike(Strike impact) {
            drums[impact.drum().ordinal()] = impact;
            if (impact.drum() != Drum.BASS) {
                var shell = StageCustomLayout.shell(impact.drum());
                Vec3 point = shell.point(impact.u() * shell.headRadius(), impact.v() * shell.headRadius(), 0);
                sticks[impact.hand()] = new Stick(point, shell.normal(), impact.strength(), impact.hand(), impact.time());
            }
        }

        void strike(CymbalStrike impact) {
            if (complete == null) return;
            complete.latest[impact.cymbal().ordinal()] = impact;
            var cymbal = StageCustomCymbals.plate(impact.cymbal());
            double u = impact.u() * cymbal.radius(), v = impact.v() * cymbal.radius();
            double lift = impact.voice() == Voice.HAT_OPEN ? StageCustomCymbals.openGap() : 0;
            Vec3 point = cymbal.point(u, v, cymbal.profile(Math.hypot(u, v)) + lift);
            sticks[impact.hand()] = new Stick(point, cymbal.normal(), impact.strength(), impact.hand(), impact.time());
        }
    }
}
