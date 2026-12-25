package org.haruyq.mediasystems.items.instrument.client;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.client.ArmPoses;
import org.haruyq.mediasystems.client.IrisCompat;
import org.haruyq.mediasystems.client.ItemRenderers;
import org.haruyq.mediasystems.client.WorldEvents;
import org.haruyq.mediasystems.client.mesh.Mesh;
import org.haruyq.mediasystems.items.instrument.InstrumentFeature;
import org.haruyq.mediasystems.items.instrument.InstrumentItem.TwoHanded;
import org.haruyq.mediasystems.items.instrument.InstrumentKind;
import org.haruyq.mediasystems.items.instrument.WearableInstruments;
import org.haruyq.mediasystems.items.melodica.client.MelodicaMesh;
import org.haruyq.mediasystems.items.melodica.client.MelodicaWear;
import org.haruyq.mediasystems.client.Worn;
import org.haruyq.mediasystems.pedalboard.client.PedalClientState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class InstrumentClient {
    private static final Deque<PlayerDraw> DRAWS = new ArrayDeque<>();
    private static final Map<MsClientEvents.SkinModel, InstrumentBody> BODIES = new EnumMap<>(MsClientEvents.SkinModel.class);

    private record Held(InteractionHand hand, ItemStack stack, TwoHanded item) {}
    private record PartState(ModelPart part, boolean skipDraw) {
        PartState(ModelPart part) { this(part, part.skipDraw); part.skipDraw = true; }
        void restore() { part.skipDraw = skipDraw; }
    }
    private record PlayerDraw(Player player, ItemStack custom, PartState[] arms) {}

    private InstrumentClient() {}

    public static void register() {
        MsClientEvents.onRegisterClientReloadListeners(reg ->
                reg.accept((ResourceManagerReloadListener) InstrumentModel::reload));
        MsClientEvents.onAddPlayerLayers(layers -> {
            for (var skin : layers.skins()) {
                PlayerRenderer renderer = layers.skin(skin);
                if (renderer != null) layers.addLayer(renderer, new HeldInstrumentLayer(renderer));
                BODIES.put(skin, new InstrumentBody(layers.context(), skin == MsClientEvents.SkinModel.SLIM));
            }
        });
        MsClientEvents.onRegisterItemRenderers(reg -> ItemRenderers.register(reg, StandaloneRenderer::new,
                InstrumentFeature.ITEMS.stream().map(e -> (Item) e.get()).toArray(Item[]::new)));

        MsClientEvents.onRenderPlayerPre(MsEvents.Priority.LOWEST, InstrumentClient::beforePlayer);
        MsClientEvents.onRenderPlayerPost(MsEvents.Priority.HIGHEST, InstrumentClient::afterPlayer);
        MsClientEvents.onRenderHand(InstrumentClient::firstPerson);
        MsClientEvents.onRenderLevelStage(MsClientEvents.RenderStage.AFTER_ENTITIES, InstrumentClient::wornInstrument);
        WorldEvents.onLevelChanged(InstrumentClient::restorePlayerDraws);
        WorldEvents.onFrameEnded(InstrumentClient::restorePlayerDraws);
        ArmPoses.add((model, player, yaw, pitch) -> {
            var held = held(player);
            if (held == null || splitArms(player) || !visible(player)) return;
            var rig = InstrumentModel.rig(held.item.kind.model);
            if (rig == null) return;
            var frame = frame(player, held);
            var mount = InstrumentPlayerPose.create(held.item.kind.model, rig, frame, model.body, model.head);
            pointArm(model.leftArm, mount.leftGrip());
            pointArm(model.rightArm, mount.rightGrip());
        });
    }

    private static void pointArm(ModelPart arm, Vector3f target) {
        var direction = new Vector3f(target).sub(arm.x / 16, arm.y / 16, arm.z / 16).normalize();
        arm.yRot = 0;
        arm.xRot = (float)Math.asin(MsMath.clamp(direction.z,-1,1));
        arm.zRot = (float)Math.atan2(-direction.x,direction.y);
    }

    private static boolean visible(Player player) {
        return !player.isInvisible() && !player.isSpectator() && !player.isVisuallySwimming()
                && !player.isFallFlying() && !player.isSleeping();
    }

    private static boolean splitArms(Player player) {
        // Armor's own layer still needs its normal arm parts and skin pose.
        return !(player.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ArmorItem);
    }

    private static Held held(Player player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof TwoHanded instrument && instrument.canPlay(player, hand)) {
                return new Held(hand, stack, instrument);
            }
        }
        return null;
    }

    private static InstrumentAnimation.Frame frame(Player player, Held held) {
        return WearableClient.frame(player, held.item.kind.model, System.nanoTime());
    }

    private static void beforePlayer(Player player, PlayerRenderer renderer) {
        var held = held(player);
        var model = renderer.getModel();
        if (held == null || !visible(player) || InstrumentModel.rig(held.item.kind.model) == null) {
            DRAWS.push(new PlayerDraw(player, ItemStack.EMPTY, null));
            return;
        }
        PartState[] arms = splitArms(player) ? new PartState[]{
                new PartState(model.leftArm), new PartState(model.rightArm),
                new PartState(model.leftSleeve), new PartState(model.rightSleeve)} : null;
        DRAWS.push(new PlayerDraw(player, held.stack, arms));
    }

    private static void afterPlayer(Player player, PlayerRenderer renderer) {
        var scope = DRAWS.peek();
        if (scope != null && scope.player == player) {
            DRAWS.pop();
            if (scope.arms != null) for (PartState arm : scope.arms) arm.restore();
        }
    }

    private static void restorePlayerDraws() {
        // Another renderer can cancel its Pre event after our listener has run.
        while (!DRAWS.isEmpty()) {
            var scope = DRAWS.pop();
            if (scope.arms != null) for (PartState arm : scope.arms) arm.restore();
        }
    }

    private static final class HeldInstrumentLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        HeldInstrumentLayer(PlayerRenderer renderer) { super(renderer); }

        @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                     float walk, float amount, float partial, float age, float yaw, float pitch) {
            var held = held(player);
            if (held == null || !visible(player)) return;
            drawWorn(pose, buffers, light, player, held, getParentModel(), splitArms(player), null);
        }
    }

    /** Exact recessed boat-jack socket center and outward exit direction in stratocaster.mesh.json metres. */
    private static final Vector3f STRAT_JACK_POS = new Vector3f(-0.052f, -0.091f, 0.0235f);
    private static final Vector3f STRAT_JACK_TIP = new Vector3f(-0.052f - 0.020f, -0.091f - 0.032f, 0.0235f + 0.042f);

    private static void drawWorn(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                 Held held, PlayerModel<AbstractClientPlayer> model, boolean arms, Vector3f eye) {
        var kind = held.item.kind.model;
        var rig = InstrumentModel.rig(kind);
        if (rig == null) return;
        var frame = frame(player, held);
        var mount = InstrumentPlayerPose.create(kind, rig, frame, model.body, model.head, eye);
        if (kind == InstrumentKind.STRATOCASTER && !IrisCompat.shadowPass()) {
            recordStratJack(player, pose.last().pose(), mount.transform());
        }
        drawMounted(pose, buffers, light, kind, held.item.modelTexture, rig, frame, mount);
        if (arms) drawArms(pose, buffers, light, mount.leftGrip(), mount.rightGrip(), kind == InstrumentKind.STRATOCASTER, player, model);
    }

    private static void recordStratJack(Player player, Matrix4f entityPose, Matrix4f mountTransform) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player.level() != mc.level) return;
        Matrix4f full = new Matrix4f(entityPose).mul(mountTransform);
        // Reject GUI entity renders (e.g., inventory screen) whose PoseStack scale is ~30 px/block instead of world ~0.94.
        float sxSq = full.getColumn(0, new Vector3f()).lengthSquared();
        if (sxSq < 0.25f || sxSq > 4.0f) return;
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        Vector3f p0 = full.transformPosition(new Vector3f(STRAT_JACK_POS));
        Vector3f p1 = full.transformPosition(new Vector3f(STRAT_JACK_TIP));
        var worldPos = cam.add(p0.x, p0.y, p0.z);
        if (worldPos.distanceToSqr(player.position().add(0, 0.9 * playerScale(player), 0)) > 2.5 * 2.5) return;
        var worldDir = new net.minecraft.world.phys.Vec3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z).normalize();
        PedalClientState.recordInstrumentJack(player.getUUID(), worldPos, worldDir);
    }

    private static void wornInstrument(MsClientEvents.LevelRenderContext event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var camera = event.camera();
        if (player == null || camera.getEntity() != player || camera.isDetached() || mc.options.hideGui
                || !player.isAlive() || !visible(player)) return;
        var held = held(player);
        boolean melodica = WearableInstruments.carriesMelodica(player);
        if (IrisCompat.shadowPass() || !melodica && (held == null || InstrumentModel.rig(held.item.kind.model) == null)) return;
        var model = BODIES.get(skinModel(player));
        if (model == null) return;

        float partial = org.haruyq.mediasystems.client.MsClientCompat.partialTick(camera);
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);

        // The world camera supplies pitch, FOV and depth. Position the model from the player's feet,
        // with the same render offset, scale and model origin vanilla uses for the other players.
        var dispatcher = mc.getEntityRenderDispatcher();
        var offset = dispatcher.getRenderer(player).getRenderOffset(player, partial);
        var origin = player.getPosition(partial).subtract(camera.getPosition()).add(offset);
        var pose = event.poseStack();
        pose.pushPose();
        pose.translate(origin.x, origin.y, origin.z);
        pose.mulPose(Axis.YP.rotationDegrees(180 - bodyYaw));
        float scale = playerScale(player) * .9375f;
        pose.scale(-scale, -scale, scale);
        // The vanilla camera sits on the neck axis. Put the shoulders three skin pixels behind
        // the eyes so looking down sights past the collar and along the fretboard.
        pose.translate(0, -1.501f, 3f / 16);
        int light = dispatcher.getPackedLightCoords(player, partial);
        var buffers = mc.renderBuffers().bufferSource();
        var wearable = melodica ? WearableClient.view(player) : null;
        long now = System.nanoTime();
        if (melodica) wearable.animate(player, now);
        boolean bentArms = splitArms(player) && (!melodica || wearable.play > .01f);
        model.draw(pose, buffers, light, player, bentArms, player.walkAnimation.position(partial),
                player.walkAnimation.speed(partial), partial, player.tickCount + partial,
                Mth.wrapDegrees(player.getViewYRot(partial) - bodyYaw), player.getViewXRot(partial));
        // Express the camera in the same model space as the hands, including crouch and player scale.
        var eye = new Vector3f((float) -origin.x, (float) -origin.y, (float) -origin.z)
                .rotateY((bodyYaw - 180) * Mth.DEG_TO_RAD).div(-scale, -scale, scale).add(0, 1.501f, -3f / 16);
        if (melodica) {
            var placement = MelodicaWear.placement(model, wearable.play, eye);
            pose.pushPose();
            Worn.place(pose, placement);
            var kind = WearableInstruments.Kind.MELODICA;
            MelodicaMesh.draw(pose, buffers, light, note -> wearable.travel(kind, note, now));
            pose.popPose();
            if (bentArms) {
                var left = placement.transformPosition(new Vector3f(MelodicaMesh.HOLD_X, MelodicaMesh.HOLD_Y, MelodicaMesh.HOLD_Z+.05f));
                float press = wearable.travel(kind, wearable.notes.lastNote(), now);
                var right = placement.transformPosition(new Vector3f(wearable.handX, MelodicaMesh.KEY_FRONT+.01f, MelodicaMesh.KEY_TOP-.030f+.008f*press));
                drawArms(pose, buffers, light, left, right, false, player, model);
            }
        } else drawWorn(pose, buffers, light, player, held, model, bentArms, eye);
        pose.popPose();
    }

    private static void firstPerson(MsClientEvents.RenderHandContext event) {
        var player = Minecraft.getInstance().player;
        if (player == null || !visible(player)) return;
        var held = held(player);
        boolean puttingAway = event.itemStack().getItem() instanceof TwoHanded previous
                && !player.getItemInHand(event.hand()).is(previous);
        if (puttingAway || held != null && InstrumentModel.rig(held.item.kind.model) != null) event.cancel();
    }

    private static void drawArms(PoseStack pose, MultiBufferSource buffers, int light, Vector3f left, Vector3f right,
                                 boolean picking, AbstractClientPlayer player,
                                 PlayerModel<?> model) {
        InstrumentPlayerArms.render(pose, buffers, light, skinTexture(player), left, right, picking,
                skinModel(player) == MsClientEvents.SkinModel.SLIM, player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE),
                player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE), model.leftArm, model.rightArm);
    }

    private static MsClientEvents.SkinModel skinModel(AbstractClientPlayer player) {
        //? if >=1.21 {
        return player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM
                ? MsClientEvents.SkinModel.SLIM : MsClientEvents.SkinModel.WIDE;
        //? } else {
        /*return "slim".equals(player.getModelName()) ? MsClientEvents.SkinModel.SLIM : MsClientEvents.SkinModel.WIDE;
        *///? }
    }

    private static ResourceLocation skinTexture(AbstractClientPlayer player) {
        //? if >=1.21 {
        return player.getSkin().texture();
        //? } else {
        /*return player.getSkinTextureLocation();
        *///? }
    }

    private static float playerScale(Player player) {
        //? if >=1.21 {
        return player.getScale();
        //? } else {
        /*return 1.0f;
        *///? }
    }

    static void drawMounted(PoseStack pose, MultiBufferSource buffers, int light, InstrumentKind kind, String finish,
                            InstrumentModel.Rig rig, InstrumentAnimation.Frame frame, InstrumentPlayerPose.Mount mount) {
        if (kind == InstrumentKind.STRATOCASTER) strap(pose,buffers,light,rig,mount);
        pose.pushPose();
        org.haruyq.mediasystems.client.MsClientCompat.mulPose(pose, mount.transform());
        InstrumentModel.render(pose,buffers,light,OverlayTexture.NO_OVERLAY,kind,finish,frame);
        pose.popPose();
    }

    private static void strap(PoseStack pose, MultiBufferSource buffers, int light, InstrumentModel.Rig rig,
                              InstrumentPlayerPose.Mount mount) {
        var pins = rig.strap_pins();
        Vector3f[] points = {
            mount.at(pins[1]), bodyPoint(mount,.226f,.245f,-.164f), bodyPoint(mount,.238f,.024f,-.145f),
            bodyPoint(mount,.235f,-.018f,-.052f), bodyPoint(mount,.232f,-.016f,.081f), bodyPoint(mount,.213f,.050f,.145f),
            bodyPoint(mount,.035f,.318f,.151f), bodyPoint(mount,-.237f,.57f,.149f),
            bodyPoint(mount,-.327f,.675f,.044f), mount.at(pins[0])
        };
        var out = buffers.getBuffer(Mesh.solid());
        Vector3f[] sides = new Vector3f[points.length];
        for (int i = 0; i < points.length; i++) {
            var delta = new Vector3f(points[Math.min(i+1,points.length-1)]).sub(points[Math.max(0,i-1)]);
            sides[i] = new Vector3f(1,0,0).fma(-delta.x/delta.lengthSquared(),delta).normalize(.023f);
        }
        for (int i = 1; i < points.length; i++) {
            var a = points[i-1]; var b = points[i];
            var delta = new Vector3f(b).sub(a);
            var n = delta.cross(sides[i], new Vector3f()).normalize();
            var c0 = new Vector3f(a).sub(sides[i-1]); var c1 = new Vector3f(b).sub(sides[i]);
            var c2 = new Vector3f(b).add(sides[i]); var c3 = new Vector3f(a).add(sides[i-1]);
            Mesh.quad(pose,out,c0.x,c0.y,c0.z,c1.x,c1.y,c1.z,c2.x,c2.y,c2.z,c3.x,c3.y,c3.z,
                    n.x,n.y,n.z, Mesh.Tile.DARK,light,OverlayTexture.NO_OVERLAY);
        }
    }

    private static Vector3f bodyPoint(InstrumentPlayerPose.Mount mount, float x, float y, float z) {
        return mount.body().transformPosition(new Vector3f(x,y,z));
    }

    private static final class StandaloneRenderer extends BlockEntityWithoutLevelRenderer {
        StandaloneRenderer() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                           MultiBufferSource buffers, int light, int overlay) {
            if (!(stack.getItem() instanceof TwoHanded item)) return;
            var scope = DRAWS.peek();
            boolean thirdPerson = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            if (thirdPerson && scope != null && stack == scope.custom) return;
            pose.pushPose();
            pose.translate(.5,.5,.5);
            InstrumentModel.centerItem(pose,item.kind.model);
            InstrumentModel.render(pose,buffers,light,overlay,item.kind.model,item.modelTexture,InstrumentAnimation.rest());
            pose.popPose();
        }
    }
}
