package org.haruyq.mediasystems.items.walkman.nws310.client;

import org.haruyq.mediasystems.client.ItemRenderers;
import org.haruyq.mediasystems.items.walkman.nws310.LoudmanFeature;
import org.haruyq.mediasystems.items.walkman.nws310.LoudmanItem;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.haruyq.mediasystems.platform.MsClientEvents;

public final class LoudmanClient {
    private LoudmanClient() {
    }

    public static void register() {
        LoudmanItem.controls = hand -> Minecraft.getInstance().setScreen(new LoudmanScreen(hand));
        MsClientEvents.onRegisterItemRenderers(reg -> ItemRenderers.register(reg, () -> {
            Minecraft mc = Minecraft.getInstance();
            return new BlockEntityWithoutLevelRenderer(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels()) {
                @Override
                public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                        MultiBufferSource buffers, int light, int overlay) {
                    if (stack.getItem() instanceof LoudmanItem loudman) {
                        pose.pushPose();
                        pose.translate(.5, .5, .5);
                        LoudmanMesh.draw(pose, buffers, light, loudman.color, LoudmanItem.tuning(stack));
                        pose.popPose();
                    }
                }
            };
        }, LoudmanFeature.all().stream().map(item -> (Item) item.get()).toArray(Item[]::new)));
    }
}
