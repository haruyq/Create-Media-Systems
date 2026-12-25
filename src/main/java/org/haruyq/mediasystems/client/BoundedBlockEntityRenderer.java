package org.haruyq.mediasystems.client;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;

/**
 * Loader-portable custom render bounding box for oversized block entities.
 * NeoForge delegates {@code getRenderBoundingBox}; Fabric and 1.20.1 Forge mark {@code shouldRenderOffScreen} and
 * frustum-cull via {@link #renderBoundingBox} in a lightweight renderer mixin.
 */
public interface BoundedBlockEntityRenderer<T extends BlockEntity> extends BlockEntityRenderer<T> {
    AABB renderBoundingBox(T blockEntity);

    //? if neoforge {
    @Override
    default AABB getRenderBoundingBox(T blockEntity) {
        return renderBoundingBox(blockEntity);
    }
    //?} else {
    /*@Override
    default boolean shouldRenderOffScreen(T blockEntity) {
        return true;
    }*/
    //?}
}
