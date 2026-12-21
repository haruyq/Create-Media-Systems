package org.haruyq.createmediasystems.items.instrument.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;

import org.haruyq.createmediasystems.client.ArmPoses;
import org.haruyq.createmediasystems.client.IrisCompat;
import org.haruyq.createmediasystems.client.ItemRenderers;
import org.haruyq.createmediasystems.client.Worn;
import org.haruyq.createmediasystems.pedalboard.client.PedalClientState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.haruyq.createmediasystems.items.instrument.InstrumentState;
import org.haruyq.createmediasystems.items.instrument.KeytarFinish;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments.Kind;
import org.haruyq.createmediasystems.items.keytar.client.KeytarMesh;
import org.haruyq.createmediasystems.items.keytar.client.KeytarWear;
import org.haruyq.createmediasystems.items.melodica.client.MelodicaMesh;
import org.haruyq.createmediasystems.items.melodica.client.MelodicaWear;
import org.haruyq.createmediasystems.items.power.ChargeableItem;

final class WearableRenderer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private WearableRenderer(PlayerRenderer renderer) {
        super(renderer);
    }

    static void register(IEventBus bus) {
        ArmPoses.add(WearableRenderer::arms);
        bus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener) KeytarMesh::reload));
        bus.addListener((EntityRenderersEvent.AddLayers event) -> {
            for (var skin : event.getSkins()) {
                if (event.getSkin(skin) instanceof PlayerRenderer renderer) renderer.addLayer(new WearableRenderer(renderer));
            }
        });
        NeoForge.EVENT_BUS.addListener(WearableRenderer::firstPerson);
        bus.addListener((RegisterClientExtensionsEvent event) -> ItemRenderers.register(event, ItemRenderer::new,
                WearableInstruments.KEYTAR.get(), WearableInstruments.MELODICA.get()));
    }

    private static void arms(HumanoidModel<?> model, Player player, float yaw, float pitch) {
        if (player.isInvisible() || player.isSpectator() || !WearableClient.shouldDraw(player)) return;
        var view = WearableClient.view(player);
        long now = System.nanoTime();
        view.animate(player, now);
        if (view.strapped(player)) {
            int note = view.notes.lastNote();
            KeytarWear.arms(model, view.ready, view.seconds, view.handX, note, view.travel(Kind.KEYTAR, note, now));
        }
        if (view.carriesMelodica(player)) {
            MelodicaWear.arms(model, view.play, view.handX, view.travel(Kind.MELODICA, view.notes.lastNote(), now));
        }
    }

    @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
            float swing, float amount, float partial, float age, float yaw, float pitch) {
        if (player.isInvisible() || player.isSpectator() || !WearableClient.shouldDraw(player)) return;
        var model = getParentModel();
        var view = WearableClient.view(player);
        long now = System.nanoTime();
        var placement = view.strapped(player) ? KeytarWear.placement(model, view.ready, view.seconds) : null;
        if (placement != null) {
            pose.pushPose();
            Worn.place(pose, placement);
            if (!IrisCompat.shadowPass()) {
                recordKeytarJack(player, pose.last().pose());
            }
            draw(pose, buffers, light, player, view, Kind.KEYTAR, now);
            pose.popPose();
            KeytarWear.strap(pose, buffers, light, model, view.ready, view.seconds);
        }
        if (view.carriesMelodica(player)) {
            pose.pushPose();
            Worn.place(pose, MelodicaWear.placement(model, view.play));
            draw(pose, buffers, light, player, view, Kind.MELODICA, now);
            pose.popPose();
        }
    }

    private static void recordKeytarJack(Player player, Matrix4f mat) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player.level() != mc.level) return;
        float sxSq = mat.getColumn(0, new Vector3f()).lengthSquared();
        if (sxSq < 0.25f || sxSq > 4.0f) return;
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        Vector3f p0 = mat.transformPosition(new Vector3f(-0.41f, -0.05f, -0.01f));
        Vector3f p1 = mat.transformPosition(new Vector3f(-0.46f, -0.08f, -0.02f));
        var worldPos = cam.add(p0.x, p0.y, p0.z);
        if (worldPos.distanceToSqr(player.position().add(0, 0.9 * player.getScale(), 0)) > 2.5 * 2.5) return;
        var worldDir = new net.minecraft.world.phys.Vec3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z).normalize();
        PedalClientState.recordInstrumentJack(player.getUUID(), worldPos, worldDir);
    }

    private static void firstPerson(RenderHandEvent event) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.isSpectator() || !player.isAlive()) return;
        boolean keyboard = WearableInstruments.ready(player);
        boolean melodica = WearableInstruments.carriesMelodica(player);
        if (melodica) {
            if (event.getItemStack().isEmpty() || event.getItemStack().is(WearableInstruments.MELODICA.get())
                    || event.getItemStack().is(WearableInstruments.KEYTAR.get())) event.setCanceled(true);
            return;
        }
        if (!keyboard) {
            if (event.getItemStack().is(WearableInstruments.KEYTAR.get())
                    || event.getItemStack().is(WearableInstruments.MELODICA.get())) event.setCanceled(true);
            return;
        }
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        var pose = event.getPoseStack();
        var view = WearableClient.view(player);
        long now = System.nanoTime();
        view.animate(player, now);
        pose.pushPose();
        float ready = Worn.ease(view.ready);
        pose.translate(Mth.lerp(ready, .56f, .07f), Mth.lerp(ready, -.82f, -.415f), -.91f);
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(ready, 49, -7)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(ready, 57, 106)));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.scale(.59f, .59f, .59f);
        draw(pose, event.getMultiBufferSource(), event.getPackedLight(), player, view, Kind.KEYTAR, now);
        pose.popPose();
    }

    private static void draw(PoseStack pose, MultiBufferSource buffers, int light, Player player, WearableClient.View view,
            Kind kind, long now) {
        if (kind == Kind.KEYTAR) {
            float bend = view.notes.kind == kind ? (view.notes.bend() - InstrumentState.CENTER_BEND) / 8192f : 0;
            KeytarMesh.draw(pose, buffers, light, OverlayTexture.NO_OVERLAY, note -> view.travel(kind, note, now),
                    view.powered(player), bend, view.notes.kind == kind ? view.notes.tone() : 0, view.finish(player));
        } else {
            MelodicaMesh.draw(pose, buffers, light, note -> view.travel(kind, note, now));
        }
    }

    private static final class ItemRenderer extends BlockEntityWithoutLevelRenderer {
        ItemRenderer() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                MultiBufferSource buffers, int light, int overlay) {
            pose.pushPose();
            pose.translate(.5, .5, .5);
            if (stack.is(WearableInstruments.KEYTAR.get())) {
                KeytarMesh.draw(pose, buffers, light, overlay, note -> 0, ChargeableItem.energy(stack) > 0, 0, 0,
                        KeytarFinish.of(stack));
            } else {
                pose.scale(1.55f, 1.55f, 1.55f);
                pose.translate(.03, 0, 0);
                MelodicaMesh.draw(pose, buffers, light, note -> 0);
            }
            pose.popPose();
        }
    }
}
