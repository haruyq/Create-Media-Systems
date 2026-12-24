package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.client.BoundedBlockEntityRenderer;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class FabricBlockEntityRenderDispatcherMixin {
    @Shadow
    @Nullable
    public abstract <E extends BlockEntity> BlockEntityRenderer<E> getRenderer(E blockEntity);

    @SuppressWarnings("unchecked")
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void mediaSystems$cullBounded(
            E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci) {
        BlockEntityRenderer<E> renderer = this.getRenderer(blockEntity);
        if (renderer instanceof BoundedBlockEntityRenderer<?> bounded) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer instanceof FabricLevelRendererAccessor accessor) {
                Frustum frustum = accessor.mediaSystems$getCapturedFrustum();
                if (frustum == null) {
                    frustum = accessor.mediaSystems$getCullingFrustum();
                }
                if (frustum != null
                        && !frustum.isVisible(((BoundedBlockEntityRenderer<E>) bounded).renderBoundingBox(blockEntity))) {
                    ci.cancel();
                }
            }
        }
    }
}
