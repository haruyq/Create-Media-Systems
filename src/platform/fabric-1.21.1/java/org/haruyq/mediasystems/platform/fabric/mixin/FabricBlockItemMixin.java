package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

@Mixin(BlockItem.class)
public abstract class FabricBlockItemMixin {
    @Inject(method = "placeBlock", at = @At("RETURN"))
    private void mediaSystems$onPlaceBlock(BlockPlaceContext context, BlockState state,
                                           CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            FabricBridgeHooks.fireBlockPlaced(context.getLevel(), context.getClickedPos(), state, context.getPlayer());
        }
    }
}
