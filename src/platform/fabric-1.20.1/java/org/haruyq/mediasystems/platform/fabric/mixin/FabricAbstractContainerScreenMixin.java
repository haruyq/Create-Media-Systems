package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

@Mixin(AbstractContainerScreen.class)
public abstract class FabricAbstractContainerScreenMixin {
    @Inject(method = "renderLabels", at = @At("TAIL"))
    private void mediaSystems$renderForeground(GuiGraphics graphics, int mouseX, int mouseY, CallbackInfo ci) {
        FabricBridgeHooks.Client.fireContainerForeground((AbstractContainerScreen<?>) (Object) this, graphics);
    }
}
