package org.haruyq.mediasystems.platform.forge.mixin;

import org.haruyq.mediasystems.platform.forge.ForgeClientPlatformServices;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.item.Item;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

/** Supplies Media Systems custom {@link IClientItemExtensions} registered via {@code MsClientEvents.onRegisterItemRenderers}. */
@Mixin(Item.class)
public abstract class ForgeItemMixin {
    @Inject(method = "getRenderPropertiesInternal", at = @At("HEAD"), cancellable = true, remap = false)
    private void mediaSystems$customItemExtensions(CallbackInfoReturnable<Object> cir) {
        IClientItemExtensions ext = ForgeClientPlatformServices.itemExtensionFor((Item) (Object) this);
        if (ext != null) {
            cir.setReturnValue(ext);
        }
    }
}
