package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.blocks.display.DisplayBlock;
import org.haruyq.mediasystems.platform.fabric.FabricDynamicLights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;

@Mixin(BlockLightEngine.class)
public abstract class FabricBlockLightEngineMixin {
    @ModifyReturnValue(method = "getEmission", at = @At("RETURN"))
    private int mediaSystems$dynamicBlockLight(int original, long pos, BlockState state) {
        if (state.getBlock() instanceof DisplayBlock) {
            return Math.max(original, FabricDynamicLights.get(pos));
        }
        return original;
    }
}
