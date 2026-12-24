package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

@Mixin(Level.class)
public abstract class FabricLevelMixin {
    @Inject(method = "updateNeighborsAt", at = @At("HEAD"))
    private void mediaSystems$onNeighborNotify(BlockPos pos, Block block, CallbackInfo ci) {
        Level self = (Level) (Object) this;
        FabricBridgeHooks.fireNeighborNotify(self, pos, self.getBlockState(pos));
    }
}
