package org.haruyq.mediasystems.mixin;

import org.haruyq.mediasystems.stream.BlockIdentity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin {
    //? if >=1.21 {
    @Inject(method = {"setLevel", "loadWithComponents"}, at = @At("TAIL"))
    //?} else {
    /*@Inject(method = {"setLevel", "load"}, at = @At("TAIL"))*/
    //?}
    private void media_systems$followSource(CallbackInfo ci) {
        BlockIdentity.loaded((BlockEntity) (Object) this);
    }
}
