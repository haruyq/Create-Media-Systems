package org.haruyq.mediasystems.blocks.broadcast.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastFeature;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastProfile;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastTowerBlock;
import org.haruyq.mediasystems.client.BlockMeshCache;
import org.haruyq.mediasystems.client.BoundedBlockEntityRenderer;
import org.haruyq.mediasystems.client.ItemRenderers;

public final class BroadcastClient {
    private BroadcastClient() {}

    public static void register() {
        MovingBroadcastAudio.register();
        MsClientEvents.onRegisterRenderers(reg ->
                reg.registerBlockEntity(BroadcastFeature.TOWER_ENTITY.get(), context -> new TowerRenderer()));
        MsClientEvents.onRegisterItemRenderers(reg -> ItemRenderers.register(reg, () -> {
            var mc = Minecraft.getInstance();
            return new BlockEntityWithoutLevelRenderer(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels()) {
                @Override
                public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                        MultiBufferSource buffers, int light, int overlay) {
                    if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof BroadcastTowerBlock head) {
                        BroadcastTowerMesh.draw(head.profile(), pose, buffers, light, overlay);
                    }
                }
            };
        }, BroadcastFeature.HORN_ITEM.get(), BroadcastFeature.DIGITAL_HORN_ITEM.get(), BroadcastFeature.ARRAY_ITEM.get()));
    }

    private static final class TowerRenderer implements BoundedBlockEntityRenderer<BroadcastTowerBlock.Tower> {
        @Override
        public void render(BroadcastTowerBlock.Tower tower, float partial, PoseStack pose, MultiBufferSource buffers,
                int light, int overlay) {
            BroadcastProfile profile = tower.profile();
            long h = BlockMeshCache.hashInit();
            h = BlockMeshCache.hashInt(h, profile.ordinal());
            h = BlockMeshCache.hashInt(h, light);
            h = BlockMeshCache.hashInt(h, overlay);
            BlockMeshCache.render(tower, pose, buffers, h, (p, b) ->
                    BroadcastTowerMesh.draw(profile, p, b, light, overlay));
        }

        @Override
        public AABB renderBoundingBox(BroadcastTowerBlock.Tower tower) {
            return new AABB(tower.getBlockPos()).inflate(.45, .5, .45);
        }
    }
}
