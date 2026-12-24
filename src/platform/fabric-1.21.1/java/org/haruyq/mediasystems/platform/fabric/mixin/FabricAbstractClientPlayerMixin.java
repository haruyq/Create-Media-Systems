package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.client.player.AbstractClientPlayer;

@Mixin(AbstractClientPlayer.class)
public abstract class FabricAbstractClientPlayerMixin {
    @ModifyReturnValue(method = "getFieldOfViewModifier", at = @At("RETURN"))
    private float mediaSystems$modifyFov(float original) {
        return FabricBridgeHooks.Client.applyFovModifier((AbstractClientPlayer) (Object) this, original);
    }
}
