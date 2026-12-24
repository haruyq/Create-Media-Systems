package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;

@Mixin(Minecraft.class)
public abstract class FabricMinecraftMixin {
    @Shadow
    @Nullable
    public LocalPlayer player;

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void mediaSystems$onStartAttack(CallbackInfoReturnable<Boolean> cir) {
        FabricBridgeHooks.Client.InteractionResult res = FabricBridgeHooks.Client.fireInteraction(true, false);
        if (res.canceled) {
            if (res.swingHand && this.player != null) {
                this.player.swing(InteractionHand.MAIN_HAND);
            }
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void mediaSystems$onStartUseItem(CallbackInfo ci) {
        FabricBridgeHooks.Client.InteractionResult res = FabricBridgeHooks.Client.fireInteraction(false, true);
        if (res.canceled) {
            if (res.swingHand && this.player != null) {
                this.player.swing(InteractionHand.MAIN_HAND);
            }
            ci.cancel();
        }
    }
}
